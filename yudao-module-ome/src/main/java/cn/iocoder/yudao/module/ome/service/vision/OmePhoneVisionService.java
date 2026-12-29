package cn.iocoder.yudao.module.ome.service.vision;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.module.ome.dal.dataobject.home.OmeHomeDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.voice.OmeVoiceInteractionDO;
import cn.iocoder.yudao.module.ome.dal.mysql.voice.OmeVoiceInteractionMapper;
import cn.iocoder.yudao.module.ome.enums.OmeEventTopicConstants;
import cn.iocoder.yudao.module.ome.service.event.OmeDomainEventPublisher;
import cn.iocoder.yudao.module.ome.service.home.OmeHomeService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.HOME_NOT_EXISTS;

/**
 * 手机端视频识别：接收小程序拍摄的短视频，服务端抽帧后交给 Qwen 识别，
 * 并把问答结果写入语音交互表，便于在「消息」页历史中回看。
 */
@Service
@Slf4j
public class OmePhoneVisionService {

    private static final int MAX_FRAMES = 5;
    private static final int MAX_VIDEO_SECONDS = 10;
    private static final Pattern FRAME_INDEX = Pattern.compile("frame_(\\d+)\\.jpg$");

    @Value("${ome.vision.ffmpeg:ffmpeg}")
    private String ffmpegPath;

    @Resource
    private OmeVisionRecognitionService recognitionService;
    @Resource
    private OmeHomeService homeService;
    @Resource
    private OmeVoiceInteractionMapper voiceInteractionMapper;
    @Resource
    private OmeDomainEventPublisher eventPublisher;

    public Map<String, Object> recognize(Long userId, byte[] videoBytes, Long homeId) {
        long start = System.currentTimeMillis();
        if (videoBytes == null || videoBytes.length == 0) {
            throw new IllegalArgumentException("没有收到视频文件");
        }
        OmeHomeDO home = resolveHome(userId, homeId);
        List<String> frames;
        try {
            frames = extractFrames(videoBytes);
        } catch (Exception ex) {
            log.warn("[phoneVision] extract frames failed", ex);
            throw new IllegalStateException("视频抽帧失败，请重新拍摄");
        }
        Map<String, Object> result;
        try {
            result = recognitionService.recognizePhoneVideo(frames);
        } catch (Exception ex) {
            log.warn("[phoneVision] qwen recognition failed", ex);
            throw new IllegalStateException("识别服务暂时不可用，请稍后重试");
        }

        String status = String.valueOf(result.getOrDefault("status", "error"));
        List<String> items = toStringList(result.get("items"));
        String summary = result.get("summary") == null ? "" : String.valueOf(result.get("summary")).trim();
        String responseText;
        boolean success = "success".equals(status);
        if (success) {
            responseText = summary;
            if (responseText.isEmpty()) {
                responseText = "识别到：" + String.join("、", items);
            }
        } else if ("no_food".equals(status)) {
            responseText = summary.isEmpty()
                    ? "没有在视频里看到明显的食材，请对准冰箱内部或食材再拍一次。"
                    : summary;
        } else {
            String message = result.get("message") == null ? "" : String.valueOf(result.get("message")).trim();
            responseText = message.isEmpty() ? "识别失败，请稍后重试。" : "识别失败：" + message;
            status = "error";
        }

        OmeVoiceInteractionDO interaction = OmeVoiceInteractionDO.builder()
                .homeId(home.getId())
                .userId(userId)
                .asrText("手机视频识别")
                .intent("phone_vision")
                .toolsJson("[\"phone_vision\"]")
                .responseText(responseText)
                .result(success ? "answered" : status)
                .latencyMs((int) (System.currentTimeMillis() - start))
                .confirmed(false)
                .build();
        try {
            voiceInteractionMapper.insert(interaction);
            eventPublisher.publish(OmeEventTopicConstants.VOICE_INTERACTION, null, Map.of(
                    "interactionId", interaction.getId(), "intent", "phone_vision"));
        } catch (Exception ex) {
            log.warn("[phoneVision] persist interaction failed", ex);
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", status);
        data.put("homeId", home.getId());
        data.put("summary", summary);
        data.put("items", items);
        data.put("responseText", responseText);
        data.put("interactionId", interaction.getId());
        data.put("latencyMs", interaction.getLatencyMs());
        data.put("createTime", interaction.getCreateTime() != null
                ? interaction.getCreateTime().toString() : null);
        return data;
    }

    private OmeHomeDO resolveHome(Long userId, Long homeId) {
        List<OmeHomeDO> homes = homeService.getHomeListByUserId(userId);
        OmeHomeDO home = homeId != null
                ? homes.stream().filter(item -> item.getId().equals(homeId)).findFirst()
                .orElseThrow(() -> exception(HOME_NOT_EXISTS))
                : homes.stream().findFirst()
                .orElseThrow(() -> exception(HOME_NOT_EXISTS));
        homeService.validateHomeAccess(userId, home.getId());
        return home;
    }

    private List<String> extractFrames(byte[] videoBytes) throws Exception {
        Path dir = Files.createTempDirectory("ome-phone-video-");
        try {
            Path input = dir.resolve("input.bin");
            Files.write(input, videoBytes);
            List<Path> files = runFfmpegFrames(dir, input, "fps=1,scale=640:-2", true);
            if (files.isEmpty()) {
                // 视频很短（不足 1 秒）时回退为只取首帧
                for (Path p : listFrames(dir)) {
                    Files.deleteIfExists(p);
                }
                files = runFfmpegFrames(dir, input, "scale=640:-2", false);
            }
            if (files.isEmpty()) {
                throw new IllegalStateException("视频里没有读到画面");
            }
            List<Path> picked = pickEvenly(files, MAX_FRAMES);
            List<String> frames = new ArrayList<>();
            for (Path file : picked) {
                frames.add(Base64.getEncoder().encodeToString(Files.readAllBytes(file)));
            }
            return frames;
        } finally {
            try (var walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try {
                        Files.deleteIfExists(p);
                    } catch (Exception ignored) {
                    }
                });
            }
        }
    }

    private List<Path> runFfmpegFrames(Path dir, Path input, String videoFilter, boolean allFrames) throws Exception {
        Path pattern = dir.resolve("frame_%d.jpg");
        Path logFile = dir.resolve("ffmpeg.log");
        List<String> cmd = new ArrayList<>();
        cmd.add(ffmpegPath);
        cmd.add("-hide_banner");
        cmd.add("-nostdin");
        cmd.add("-loglevel");
        cmd.add("error");
        cmd.add("-t");
        cmd.add(String.valueOf(MAX_VIDEO_SECONDS));
        cmd.add("-i");
        cmd.add(input.toString());
        cmd.add("-an");
        cmd.add("-vf");
        cmd.add(videoFilter);
        if (!allFrames) {
            cmd.add("-frames:v");
            cmd.add("1");
        }
        cmd.add("-q:v");
        cmd.add("3");
        cmd.add("-y");
        cmd.add(pattern.toString());
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.redirectErrorStream(true);
        pb.redirectOutput(logFile.toFile());
        Process process = pb.start();
        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("server ffmpeg timed out");
        }
        String logText = Files.exists(logFile) ? Files.readString(logFile, StandardCharsets.UTF_8) : "";
        if (process.exitValue() != 0) {
            String tail = logText.length() > 500 ? logText.substring(logText.length() - 500) : logText;
            log.warn("[phoneVision] ffmpeg exit {}: {}", process.exitValue(), tail);
            return List.of();
        }
        return listFrames(dir);
    }

    private List<Path> listFrames(Path dir) throws Exception {
        List<Path> files = new ArrayList<>();
        try (var walk = Files.walk(dir)) {
            walk.filter(p -> FRAME_INDEX.matcher(p.getFileName().toString()).matches())
                    .forEach(files::add);
        }
        files.sort(Comparator.comparingInt(p -> {
            Matcher m = FRAME_INDEX.matcher(p.getFileName().toString());
            return m.find() ? Integer.parseInt(m.group(1)) : Integer.MAX_VALUE;
        }));
        return files;
    }

    private List<Path> pickEvenly(List<Path> files, int max) {
        if (files.size() <= max) {
            return files;
        }
        List<Path> picked = new ArrayList<>();
        double step = (files.size() - 1) / (double) (max - 1);
        for (int i = 0; i < max; i++) {
            int idx = (int) Math.round(i * step);
            idx = Math.min(files.size() - 1, Math.max(0, idx));
            Path candidate = files.get(idx);
            if (!picked.contains(candidate)) {
                picked.add(candidate);
            }
        }
        return picked;
    }

    private static List<String> toStringList(Object value) {
        List<String> out = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item == null) continue;
                String text = String.valueOf(item).trim();
                if (!text.isEmpty()) out.add(text);
            }
        } else if (value != null && StrUtil.isNotBlank(String.valueOf(value))) {
            out.add(String.valueOf(value).trim());
        }
        return out;
    }
}
