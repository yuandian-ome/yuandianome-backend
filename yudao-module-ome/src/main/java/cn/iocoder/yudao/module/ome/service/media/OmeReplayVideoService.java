package cn.iocoder.yudao.module.ome.service.media;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.ome.controller.app.media.vo.AppOmeMediaReplayRespVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.session.OmeFridgeSessionDO;
import cn.iocoder.yudao.module.ome.dal.mysql.session.OmeFridgeSessionMapper;
import cn.iocoder.yudao.module.ome.framework.config.OmeProperties;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceService;
import cn.iocoder.yudao.module.ome.service.home.OmeHomeService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 设备每次开门拍摄的视频（最终 MP4 由设备上传到独立回看服务）。
 * 本服务负责从回看服务读取列表，并通过 sessionId 关联到家庭 / 设备的开门会话。
 */
@Service
@Slf4j
public class OmeReplayVideoService {

    private static final Pattern VIDEO_ID_PATTERN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_-]{0,79}$");
    private static final Pattern SESSION_ID_PATTERN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,79}$");
    private static final Pattern SESSION_NAME_PATTERN = Pattern.compile("^yuandianome_(.+?)(?:\\.[A-Za-z0-9]+)?$");
    private static final DateTimeFormatter DISPLAY_FMT = DateTimeFormatter.ofPattern("M月d日 HH:mm");
    private static final String DEFAULT_REPLAY_BASE_URL = "http://127.0.0.1:3000";
    private static final long VIDEO_LIST_CACHE_TTL_MS = 5_000L;
    private static final int VIDEO_FETCH_PAGE_SIZE = 100;

    @Resource
    private OmeProperties omeProperties;
    @Resource
    private OmeDeviceService deviceService;
    @Resource
    private OmeHomeService homeService;
    @Resource
    private OmeFridgeSessionMapper sessionMapper;
    /** 按页缓存回看服务列表，避免翻页/多用户同时请求时反复穿透到 Node 服务 */
    private final ConcurrentHashMap<String, VideoPageCache> videoPageCache = new ConcurrentHashMap<>();

    private static final class VideoPageCache {
        private final long expiresAt;
        private final List<Map<String, Object>> videos;

        private VideoPageCache(long expiresAt, List<Map<String, Object>> videos) {
            this.expiresAt = expiresAt;
            this.videos = videos;
        }
    }

    /**
     * 当前用户可见的开门录像列表（按开门时间倒序）。playUrl 由 Controller 统一填充。
     */
    public List<AppOmeMediaReplayRespVO> listForUser(Long userId, Long homeId) {
        return listForUser(userId, homeId, 0, Integer.MAX_VALUE);
    }

    public List<AppOmeMediaReplayRespVO> listForUser(Long userId, Long homeId, int offset, int limit) {
        List<OmeDeviceDO> devices = resolveDevices(userId, homeId);
        if (devices.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Long> deviceIds = new HashSet<>();
        for (OmeDeviceDO device : devices) {
            if (device.getId() != null) {
                deviceIds.add(device.getId());
            }
        }
        if (deviceIds.isEmpty()) {
            return Collections.emptyList();
        }

        List<Map<String, Object>> videos = new ArrayList<>();
        int cursor = Math.max(0, offset);
        int remaining = Math.max(1, Math.min(limit, 10000));
        while (remaining > 0) {
            int batch = Math.min(100, remaining);
            List<Map<String, Object>> page = fetchVideos(cursor, batch);
            videos.addAll(page);
            if (page.size() < batch) break;
            cursor += page.size();
            remaining -= page.size();
        }
        if (videos.isEmpty()) {
            return Collections.emptyList();
        }

        Set<String> sessionNos = new LinkedHashSet<>();
        for (Map<String, Object> video : videos) {
            String sessionNo = resolveSessionNo(video);
            if (StrUtil.isNotBlank(sessionNo)) {
                sessionNos.add(sessionNo);
            }
        }
        if (sessionNos.isEmpty()) {
            return Collections.emptyList();
        }

        Map<String, OmeFridgeSessionDO> sessionByNo = new HashMap<>();
        for (OmeFridgeSessionDO session : sessionMapper.selectListBySessionNos(sessionNos)) {
            if (StrUtil.isNotBlank(session.getSessionNo())) {
                sessionByNo.putIfAbsent(session.getSessionNo(), session);
            }
        }

        List<AppOmeMediaReplayRespVO> result = new ArrayList<>();
        for (Map<String, Object> video : videos) {
            String sessionNo = resolveSessionNo(video);
            if (StrUtil.isBlank(sessionNo)) {
                continue;
            }
            OmeFridgeSessionDO session = sessionByNo.get(sessionNo);
            if (session == null || session.getDeviceId() == null || !deviceIds.contains(session.getDeviceId())) {
                continue;
            }
            result.add(toReplayVO(video, session));
        }
        result.sort(Comparator.comparing(AppOmeMediaReplayRespVO::getCreateTime,
                Comparator.nullsLast(Comparator.<LocalDateTime>reverseOrder())));
        return result;
    }

    /**
     * 校验当前用户是否有权播放指定的开门录像
     */
    public boolean validateAccess(Long userId, String videoId) {
        if (StrUtil.isBlank(videoId) || !VIDEO_ID_PATTERN.matcher(videoId).matches()) {
            return false;
        }
        Map<String, Object> video = fetchVideo(videoId);
        if (video == null) {
            return false;
        }
        String sessionNo = resolveSessionNo(video);
        if (StrUtil.isBlank(sessionNo)) {
            return false;
        }
        OmeFridgeSessionDO session = sessionMapper.selectBySessionNo(sessionNo);
        if (session == null || session.getDeviceId() == null) {
            return false;
        }
        List<OmeDeviceDO> devices = deviceService.getDeviceListByUserId(userId);
        return devices.stream().anyMatch(device -> session.getDeviceId().equals(device.getId()));
    }

    public String getReplayBaseUrl() {
        return StrUtil.removeSuffix(
                StrUtil.blankToDefault(omeProperties.getMedia().getReplayBaseUrl(), DEFAULT_REPLAY_BASE_URL), "/");
    }

    private List<OmeDeviceDO> resolveDevices(Long userId, Long homeId) {
        List<OmeDeviceDO> devices = deviceService.getDeviceListByUserId(userId);
        if (homeId == null) {
            return devices;
        }
        homeService.validateHomeAccess(userId, homeId);
        return devices.stream().filter(device -> homeId.equals(device.getHomeId())).toList();
    }

    /**
     * 按开门会话号批量获取回看服务中的视频元数据，key 为 sessionNo。
     */
    public Map<String, Map<String, Object>> fetchVideosBySessionNos(Collection<String> sessionNos) {
        Map<String, Map<String, Object>> result = new HashMap<>();
        if (sessionNos == null || sessionNos.isEmpty()) {
            return result;
        }
        List<String> valid = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String sessionNo : sessionNos) {
            if (StrUtil.isBlank(sessionNo) || !SESSION_ID_PATTERN.matcher(sessionNo).matches()) {
                continue;
            }
            if (seen.add(sessionNo)) {
                valid.add(sessionNo);
            }
        }
        for (int start = 0; start < valid.size(); start += 100) {
            List<String> chunk = valid.subList(start, Math.min(start + 100, valid.size()));
            try {
                String joined = URLEncoder.encode(String.join(",", chunk), StandardCharsets.UTF_8);
                String body = httpGet(getReplayBaseUrl() + "/api/videos/by-sessions?sessionIds=" + joined);
                if (StrUtil.isBlank(body)) {
                    continue;
                }
                Map<String, Object> root = JsonUtils.parseMap(body);
                if (root == null || !(root.get("data") instanceof List<?> list)) {
                    continue;
                }
                for (Object item : list) {
                    if (!(item instanceof Map<?, ?> map)) {
                        continue;
                    }
                    Map<String, Object> video = toStringKeyMap(map);
                    String sessionNo = resolveSessionNo(video);
                    if (StrUtil.isNotBlank(sessionNo)) {
                        result.putIfAbsent(sessionNo, video);
                    }
                }
            } catch (Exception ex) {
                log.warn("[replay] 批量查询回看视频失败 err={}", ex.getMessage());
            }
        }
        return result;
    }

    public AppOmeMediaReplayRespVO toReplayVO(Map<String, Object> video, OmeFridgeSessionDO session) {
        LocalDateTime createdAt = parseDateTime(video.get("createdAt"));
        LocalDateTime openedAt = session.getOpenedAt();
        AppOmeMediaReplayRespVO vo = new AppOmeMediaReplayRespVO();
        vo.setId(session.getId());
        vo.setSessionId(session.getId());
        vo.setDeviceId(session.getDeviceId());
        vo.setMediaType("event_clip");
        vo.setVideoId(str(video.get("id")));
        vo.setOssKey(StrUtil.blankToDefault(str(video.get("filename")), str(video.get("originalName"))));
        vo.setMime(StrUtil.blankToDefault(str(video.get("mimeType")), "video/mp4"));
        vo.setSize(longVal(video.get("size")));
        vo.setStatus("uploaded");
        LocalDateTime displayTime = openedAt != null ? openedAt : createdAt;
        vo.setCreateTime(displayTime);
        if (openedAt != null) {
            vo.setOriginalName(openedAt.format(DISPLAY_FMT) + " 开门录像");
        } else if (StrUtil.isNotBlank(str(video.get("originalName")))) {
            vo.setOriginalName(str(video.get("originalName")));
        } else {
            vo.setOriginalName("开门录像");
        }
        return vo;
    }

    private List<Map<String, Object>> fetchVideos(int offset, int limit) {
        int safeOffset = Math.max(0, offset);
        int safeLimit = Math.min(200, Math.max(1, limit));
        String cacheKey = safeOffset + ":" + safeLimit;
        long now = System.currentTimeMillis();
        VideoPageCache cached = videoPageCache.get(cacheKey);
        if (cached != null && cached.expiresAt > now) {
            return cached.videos;
        }
        String body = httpGet(getReplayBaseUrl() + "/api/videos?offset=" + safeOffset + "&limit=" + safeLimit);
        if (StrUtil.isBlank(body)) {
            return Collections.emptyList();
        }
        Map<String, Object> root = JsonUtils.parseMap(body);
        if (root == null || !(root.get("data") instanceof List<?> list)) {
            return Collections.emptyList();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof Map<?, ?> map) {
                result.add(toStringKeyMap(map));
            }
        }
        List<Map<String, Object>> cachedPage = Collections.unmodifiableList(result);
        if (videoPageCache.size() > 512) {
            videoPageCache.entrySet().removeIf(entry -> entry.getValue().expiresAt <= now);
        }
        videoPageCache.put(cacheKey, new VideoPageCache(now + VIDEO_LIST_CACHE_TTL_MS, cachedPage));
        return cachedPage;
    }

    private Map<String, Object> fetchVideo(String videoId) {
        String body = httpGet(getReplayBaseUrl() + "/api/videos/" + videoId);
        if (StrUtil.isBlank(body)) {
            return null;
        }
        Map<String, Object> root = JsonUtils.parseMap(body);
        if (root == null) {
            return null;
        }
        Object data = root.get("data");
        return data instanceof Map<?, ?> map ? toStringKeyMap(map) : null;
    }

    private Map<String, Object> toStringKeyMap(Map<?, ?> map) {
        Map<String, Object> result = new HashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() != null) {
                result.put(String.valueOf(entry.getKey()), entry.getValue());
            }
        }
        return result;
    }

    private String resolveSessionNo(Map<String, Object> video) {
        String supplied = str(video.get("sessionId"));
        if (StrUtil.isNotBlank(supplied) && SESSION_ID_PATTERN.matcher(supplied).matches()) {
            return supplied;
        }
        return parseSessionIdFromName(str(video.get("originalName")));
    }

    private String parseSessionIdFromName(String name) {
        Matcher matcher = SESSION_NAME_PATTERN.matcher(StrUtil.blankToDefault(name, ""));
        if (!matcher.matches()) {
            return "";
        }
        String sessionId = matcher.group(1);
        return SESSION_ID_PATTERN.matcher(sessionId).matches() ? sessionId : "";
    }

    private String httpGet(String url) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) URI.create(url).toURL().openConnection();
            conn.setConnectTimeout(3000);
            conn.setReadTimeout(5000);
            conn.setRequestMethod("GET");
            if (StrUtil.isNotBlank(omeProperties.getMedia().getReplayServiceSecret())) {
                conn.setRequestProperty("X-Ome-Replay-Secret", omeProperties.getMedia().getReplayServiceSecret());
            }
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) {
                return null;
            }
            try (InputStream in = conn.getInputStream()) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (Exception ex) {
            log.warn("[replay] 请求回看服务失败 url={} err={}", url, ex.getMessage());
            return null;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private static Long longVal(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private static LocalDateTime parseDateTime(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(text).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        } catch (Exception ignored) {
            // try instant / local datetime below
        }
        try {
            return LocalDateTime.ofInstant(Instant.parse(text), ZoneId.systemDefault());
        } catch (Exception ignored) {
            // try plain local datetime below
        }
        try {
            return LocalDateTime.parse(text.replace(' ', 'T'));
        } catch (Exception ignored) {
            return null;
        }
    }
}
