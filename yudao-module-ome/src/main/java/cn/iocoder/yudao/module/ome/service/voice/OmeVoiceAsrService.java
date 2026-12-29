package cn.iocoder.yudao.module.ome.service.voice;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.module.ome.service.vision.OmeVisionRecognitionService;
import com.alibaba.dashscope.audio.omni.OmniRealtimeAudioFormat;
import com.alibaba.dashscope.audio.omni.OmniRealtimeCallback;
import com.alibaba.dashscope.audio.omni.OmniRealtimeConfig;
import com.alibaba.dashscope.audio.omni.OmniRealtimeConversation;
import com.alibaba.dashscope.audio.omni.OmniRealtimeModality;
import com.alibaba.dashscope.audio.omni.OmniRealtimeParam;
import com.google.gson.JsonObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 小程序语音输入转写：复用 DashScope Qwen Omni Realtime 实时链路，
 * 将 16kHz 单声道 16bit PCM（或 WAV）一次性转写为文本后交给 OmeVoiceService 处理。
 */
@Service
@Slf4j
public class OmeVoiceAsrService {

    private static final String TRANSCRIBE_SESSION_INSTRUCTION =
            "你是语音转写助手。请把用户说的语音内容原样转写为简体中文文字，只输出转写文本，不要回答、解释或补充。";
    private static final String TRANSCRIBE_RESPONSE_INSTRUCTION =
            "请把上面音频中用户说的话转写为简体中文文字，只输出转写结果，不要回答或解释。";
    private static final int SAMPLE_RATE = 16000;
    private static final int BITS_PER_SAMPLE = 16;
    private static final int CHANNELS = 1;
    private static final int MIN_PCM_BYTES = 3200; // 约 0.1 秒
    private static final int MAX_PCM_BYTES = 60 * SAMPLE_RATE * CHANNELS * BITS_PER_SAMPLE / 8;
    private static final int AUDIO_CHUNK_BYTES = 16000;

    @Value("${DASHSCOPE_API_KEY:}")
    private String apiKey;

    @Value("${ome.vision.qwen-url:wss://dashscope.aliyuncs.com/api-ws/v1/realtime}")
    private String qwenUrl;

    public String transcribe(byte[] fileBytes) {
        if (fileBytes == null || fileBytes.length == 0) {
            throw new IllegalArgumentException("没有收到语音数据");
        }
        byte[] pcm = extractPcm(fileBytes);
        if (pcm.length < MIN_PCM_BYTES) {
            throw new IllegalArgumentException("说话时间太短，请再说一次");
        }
        if (pcm.length > MAX_PCM_BYTES) {
            throw new IllegalArgumentException("语音过长，请控制在 60 秒以内");
        }
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("语音识别服务未配置（DASHSCOPE_API_KEY），请改用文字提问");
        }
        OmniRealtimeConversation conversation = null;
        try {
            CompletableFuture<String> future = new CompletableFuture<>();
            StringBuilder responseText = new StringBuilder();
            AtomicReference<String> inputTranscript = new AtomicReference<>("");
            OmniRealtimeParam param = OmniRealtimeParam.builder()
                    .model(OmeVisionRecognitionService.MODEL)
                    .apikey(apiKey)
                    .url(qwenUrl)
                    .build();
            conversation = new OmniRealtimeConversation(param, new OmniRealtimeCallback() {
                @Override
                public void onOpen() {
                }

                @Override
                public void onError(Throwable throwable) {
                    future.completeExceptionally(throwable);
                }

                @Override
                public void onClose(int code, String reason) {
                    if (!future.isDone()) {
                        future.completeExceptionally(new IllegalStateException("Qwen 连接已关闭: " + code + " " + reason));
                    }
                }

                @Override
                public void onEvent(JsonObject message) {
                    String type = message.has("type") ? message.get("type").getAsString() : "";
                    if ("response.text.delta".equals(type) || "response.audio_transcript.delta".equals(type)) {
                        if (message.has("delta")) {
                            responseText.append(message.get("delta").getAsString());
                        }
                        return;
                    }
                    if ("conversation.item.input_audio_transcription.completed".equals(type)
                            || "conversation.item.input_audio_transcription.done".equals(type)) {
                        if (message.has("transcript")) {
                            inputTranscript.set(message.get("transcript").getAsString());
                        }
                        return;
                    }
                    if ("response.done".equals(type)) {
                        String result = StrUtil.blankToDefault(responseText.toString(), inputTranscript.get());
                        future.complete(result);
                        return;
                    }
                    if ("error".equals(type)) {
                        future.completeExceptionally(new IllegalStateException(message.toString()));
                    }
                }
            });
            conversation.connect();
            Map<String, Object> extra = new HashMap<>();
            extra.put("instructions", TRANSCRIBE_SESSION_INSTRUCTION);
            extra.put("temperature", 0.1);
            extra.put("smooth_output", false);
            conversation.updateSession(OmniRealtimeConfig.builder()
                    .modalities(List.of(OmniRealtimeModality.TEXT))
                    .voice("Tina")
                    .inputAudioFormat(OmniRealtimeAudioFormat.PCM_16000HZ_MONO_16BIT)
                    .outputAudioFormat(OmniRealtimeAudioFormat.PCM_24000HZ_MONO_16BIT)
                    .enableTurnDetection(false)
                    .enableInputAudioTranscription(true)
                    .parameters(extra)
                    .build());
            for (int offset = 0; offset < pcm.length; offset += AUDIO_CHUNK_BYTES) {
                int end = Math.min(pcm.length, offset + AUDIO_CHUNK_BYTES);
                byte[] chunk = Arrays.copyOfRange(pcm, offset, end);
                conversation.appendAudio(Base64.getEncoder().encodeToString(chunk));
                try {
                    Thread.sleep(5L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("语音转写被中断", interrupted);
                }
            }
            conversation.commit();
            conversation.createResponse(TRANSCRIBE_RESPONSE_INSTRUCTION, List.of(OmniRealtimeModality.TEXT));
            String result = future.get(30, TimeUnit.SECONDS);
            return cleanTranscript(result);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            throw ex;
        } catch (TimeoutException ex) {
            throw new IllegalStateException("语音识别超时，请重试或改用文字提问", ex);
        } catch (ExecutionException ex) {
            throw new IllegalStateException("语音识别失败：" + rootMessage(ex), ex.getCause());
        } catch (Exception ex) {
            throw new IllegalStateException("语音识别失败：" + rootMessage(ex), ex);
        } finally {
            if (conversation != null) {
                try {
                    conversation.close();
                } catch (Exception ex) {
                    log.debug("[voice.asr] close conversation failed", ex);
                }
            }
        }
    }

    private String cleanTranscript(String raw) {
        String text = StrUtil.blankToDefault(raw, "").trim();
        if (text.startsWith("“") && text.endsWith("”")) {
            text = text.substring(1, text.length() - 1).trim();
        }
        if (text.startsWith("\"") && text.endsWith("\"")) {
            text = text.substring(1, text.length() - 1).trim();
        }
        if (text.isBlank()) {
            throw new IllegalArgumentException("没有听清，请再说一次");
        }
        return text;
    }

    /**
     * 兼容小程序录音上传的 WAV（16kHz 单声道 16bit）与裸 PCM 数据。
     */
    private byte[] extractPcm(byte[] raw) {
        if (raw.length > 12
                && raw[0] == 'R' && raw[1] == 'I' && raw[2] == 'F' && raw[3] == 'F'
                && raw[8] == 'W' && raw[9] == 'A' && raw[10] == 'V' && raw[11] == 'E') {
            int offset = 12;
            while (offset + 8 <= raw.length) {
                String id = new String(raw, offset, 4, StandardCharsets.ISO_8859_1);
                long size = readLittleEndianUInt32(raw, offset + 4);
                int dataStart = offset + 8;
                if ("data".equals(id)) {
                    int available = raw.length - dataStart;
                    int length = size <= 0 || size > available ? available : (int) size;
                    return Arrays.copyOfRange(raw, dataStart, dataStart + length);
                }
                if (size < 0 || size > raw.length - dataStart) {
                    break;
                }
                offset = dataStart + (int) size + ((int) size & 1);
            }
            return raw.length > 44 ? Arrays.copyOfRange(raw, 44, raw.length) : new byte[0];
        }
        if (raw.length > 3 && raw[0] == 'I' && raw[1] == 'D' && raw[2] == '3') {
            throw new IllegalArgumentException("暂不支持该音频格式，请使用 WAV 或 PCM 录音");
        }
        return raw;
    }

    private long readLittleEndianUInt32(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFFL)
                | ((bytes[offset + 1] & 0xFFL) << 8)
                | ((bytes[offset + 2] & 0xFFL) << 16)
                | ((bytes[offset + 3] & 0xFFL) << 24);
    }

    private String rootMessage(Throwable throwable) {
        Throwable cur = throwable;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        return StrUtil.blankToDefault(cur.getMessage(), cur.getClass().getSimpleName());
    }
}
