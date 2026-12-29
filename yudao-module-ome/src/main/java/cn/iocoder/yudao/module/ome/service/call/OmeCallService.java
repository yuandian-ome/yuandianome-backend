package cn.iocoder.yudao.module.ome.service.call;

import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceMapper;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceService;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 畅连通话：手机端与冰箱设备之间的实时画面 + 语音对讲中继。
 *
 * 设备侧通过长轮询接入（/ome/call/device/*），手机端通过 App 接口发起/监听/挂断。
 * 所有会话状态保存在内存中，不落库：
 *  - 画面：设备从 RTSP 抽 JPEG 帧上传，本服务仅保留每个通话的最新一帧供手机端轮询；
 *  - 上行语音：手机录音 PCM 分片上传后进入有界队列，设备端拉取并播放到喇叭；
 *  - 长时间无手机端活动、设备未接听或达到最大时长时自动结束会话。
 */
@Service
@Slf4j
public class OmeCallService {

    /** 设备接听超时：15 秒内无设备响应则提示未响应 */
    private static final long RING_TIMEOUT_MS = 15_000L;
    /** 手机端无心跳活动（状态/画面/音频请求）超过 35 秒自动挂断 */
    private static final long ACTIVE_IDLE_TIMEOUT_MS = 35_000L;
    /** 单次通话最大时长 10 分钟 */
    private static final long MAX_CALL_MS = 10 * 60_000L;
    /** 已结束会话保留一段时间供手机端查询最终状态 */
    private static final long ENDED_RETAIN_MS = 120_000L;
    /** 设备待播放语音队列上限（约 1 秒 16k 单声道 PCM）：超出时丢弃最旧分片，保证对讲实时、不堆积延迟 */
    private static final int MAX_AUDIO_QUEUE_BYTES = 32 * 1024;
    /** 单次手机端音频分片上限 */
    private static final int MAX_AUDIO_CHUNK_BYTES = 64 * 1024;
    /** 单帧 JPEG 上限 */
    private static final int MAX_FRAME_BYTES = 1024 * 1024;

    private final Map<String, CallSession> calls = new ConcurrentHashMap<>();
    /** 设备端「等待来电」长轮询的唤醒监视器 */
    private final Object incomingLock = new Object();

    @Resource
    private OmeDeviceService deviceService;
    @Resource
    private OmeDeviceMapper deviceMapper;

    // ------------------------------------------------------------------
    // 手机端
    // ------------------------------------------------------------------

    public Map<String, Object> startCall(Long userId, Long deviceId) {
        if (deviceId == null) {
            throw new IllegalArgumentException("deviceId required");
        }
        OmeDeviceDO device = deviceService.validateDeviceAccess(userId, deviceId);
        if (!"bound".equals(device.getStatus())) {
            throw new IllegalStateException("设备未绑定，无法发起通话");
        }
        if (!StringUtils.hasText(device.getSn())) {
            throw new IllegalStateException("设备序列号缺失，无法发起通话");
        }
        long now = System.currentTimeMillis();
        cleanupExpired(now);
        // 同一用户仅保留一路通话，避免旧通话占用设备麦克风/喇叭
        for (CallSession old : calls.values()) {
            if (Objects.equals(old.userId, userId) && !old.isTerminal()) {
                synchronized (old.lock) {
                    endLocked(old, now, "ended", null, "用户发起了新的通话");
                }
            }
        }
        String callId = UUID.randomUUID().toString().replace("-", "");
        CallSession session = new CallSession(callId, userId, device.getId(), device.getHomeId(),
                device.getSn().trim(), device.getName() == null ? "冰箱设备" : device.getName());
        calls.put(callId, session);
        synchronized (incomingLock) {
            incomingLock.notifyAll();
        }
        log.info("[call.start] callId={} deviceId={} userId={}", callId, deviceId, userId);
        Map<String, Object> data = viewLocked(session, now);
        data.put("framePath", "/ome/call/frame?callId=" + callId);
        data.put("audioPath", "/ome/call/audio?callId=" + callId);
        return data;
    }

    public Map<String, Object> getStatus(Long userId, String callId) {
        CallSession session = requireUserCall(userId, callId);
        long now = System.currentTimeMillis();
        synchronized (session.lock) {
            expireLocked(session, now);
            if (!session.isTerminal()) {
                session.lastPhoneAt = now;
            }
            return viewLocked(session, now);
        }
    }

    /**
     * 获取设备实时画面。支持长轮询：sinceSeq 为手机端最近已渲染的帧序号，
     * 服务端等待直到出现更新帧、会话结束或 waitMs 超时，避免手机端空轮询和重复下载同一帧。
     */
    public FrameResult getFrame(Long userId, String callId, Long sinceSeq, Long waitMs) {
        CallSession session = requireUserCall(userId, callId);
        long boundedWait = waitMs == null ? 0L : Math.max(0L, Math.min(waitMs, 2_000L));
        long deadline = System.currentTimeMillis() + boundedWait;
        synchronized (session.lock) {
            while (true) {
                long now = System.currentTimeMillis();
                expireLocked(session, now);
                if (!session.isTerminal()) {
                    session.lastPhoneAt = now;
                }
                boolean hasNewerFrame = session.latestFrame != null
                        && (sinceSeq == null || sinceSeq < 0 || session.frameSeq > sinceSeq);
                if (hasNewerFrame || session.isTerminal() || boundedWait <= 0) {
                    return frameResult(session, hasNewerFrame ? session.latestFrame : null);
                }
                long left = deadline - now;
                if (left <= 0) {
                    return frameResult(session, null);
                }
                try {
                    session.lock.wait(Math.min(left, 300L));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return frameResult(session, null);
                }
            }
        }
    }

    private static FrameResult frameResult(CallSession session, byte[] frame) {
        FrameResult result = new FrameResult();
        result.frame = frame;
        result.frameSeq = session.frameSeq;
        result.status = session.status;
        result.error = session.error;
        return result;
    }

    public void pushPhoneAudio(Long userId, String callId, byte[] audio) {
        if (audio == null || audio.length == 0) {
            return;
        }
        if (audio.length > MAX_AUDIO_CHUNK_BYTES) {
            throw new IllegalArgumentException("单次语音分片过大");
        }
        CallSession session = requireUserCall(userId, callId);
        long now = System.currentTimeMillis();
        synchronized (session.lock) {
            expireLocked(session, now);
            session.lastPhoneAt = now;
            if (!"active".equals(session.status)) {
                throw new IllegalStateException("通话未连接或已结束");
            }
            session.audioChunks.addLast(audio);
            session.audioBytes += audio.length;
            while (session.audioBytes > MAX_AUDIO_QUEUE_BYTES && !session.audioChunks.isEmpty()) {
                byte[] dropped = session.audioChunks.removeFirst();
                session.audioBytes -= dropped.length;
            }
            session.lock.notifyAll();
        }
    }

    public Map<String, Object> endCall(Long userId, String callId) {
        CallSession session = requireUserCall(userId, callId);
        long now = System.currentTimeMillis();
        Map<String, Object> data;
        synchronized (session.lock) {
            endLocked(session, now, "ended", null, "用户挂断");
            data = viewLocked(session, now);
        }
        synchronized (incomingLock) {
            incomingLock.notifyAll();
        }
        return data;
    }

    // ------------------------------------------------------------------
    // 设备端
    // ------------------------------------------------------------------

    /**
     * 设备长轮询获取待接听的通话；超时无来电返回 null。
     */
    public Map<String, Object> waitIncomingCall(String deviceSn, long timeoutMs) {
        if (!StringUtils.hasText(deviceSn)) {
            throw new IllegalArgumentException("deviceSn required");
        }
        OmeDeviceDO device = deviceMapper.selectBoundBySn(deviceSn.trim());
        if (device == null) {
            throw new IllegalArgumentException("device not found or not bound");
        }
        long boundedTimeout = Math.max(0L, Math.min(timeoutMs, 25_000L));
        long deadline = System.currentTimeMillis() + boundedTimeout;
        while (true) {
            long now = System.currentTimeMillis();
            cleanupExpired(now);
            CallSession found = findRingingCall(device.getId());
            if (found != null) {
                return incomingView(found, now);
            }
            long left = deadline - now;
            if (left <= 0) {
                return null;
            }
            synchronized (incomingLock) {
                now = System.currentTimeMillis();
                cleanupExpired(now);
                found = findRingingCall(device.getId());
                if (found != null) {
                    return incomingView(found, now);
                }
                left = deadline - now;
                if (left <= 0) {
                    return null;
                }
                try {
                    incomingLock.wait(Math.min(left, 500L));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }
        }
    }

    public Map<String, Object> acceptCall(String deviceSn, String callId) {
        CallSession session = requireDeviceCall(deviceSn, callId);
        long now = System.currentTimeMillis();
        synchronized (session.lock) {
            expireLocked(session, now);
            if ("ringing".equals(session.status)) {
                session.status = "active";
                session.acceptedAt = now;
                session.lastPhoneAt = now;
                session.lock.notifyAll();
                log.info("[call.accept] callId={} deviceSn={}", callId, deviceSn);
            } else if (!"active".equals(session.status)) {
                throw new IllegalStateException(session.error != null ? session.error : "通话已结束");
            }
            return viewLocked(session, now);
        }
    }

    public void pushFrame(String deviceSn, String callId, byte[] frame) {
        if (frame == null || frame.length == 0) {
            return;
        }
        if (frame.length > MAX_FRAME_BYTES) {
            throw new IllegalArgumentException("frame too large");
        }
        CallSession session = requireDeviceCall(deviceSn, callId);
        long now = System.currentTimeMillis();
        synchronized (session.lock) {
            expireLocked(session, now);
            if (!"active".equals(session.status)) {
                // 会话已结束：静默忽略，设备端由后续状态/音频拉取感知挂断
                return;
            }
            session.latestFrame = frame;
            session.frameSeq++;
            session.frameAt = now;
            session.lock.notifyAll();
        }
    }

    /**
     * 设备端拉取待播放的语音分片：有数据立即返回；通话结束/失败时 data 为空并返回终态；
     * 等待超时且通话仍进行时 data 为空且 status=active。
     */
    public AudioPull pullAudio(String deviceSn, String callId, long timeoutMs) {
        CallSession session = requireDeviceCall(deviceSn, callId);
        long boundedTimeout = Math.max(0L, Math.min(timeoutMs, 5_000L));
        long deadline = System.currentTimeMillis() + boundedTimeout;
        synchronized (session.lock) {
            while (true) {
                long now = System.currentTimeMillis();
                expireLocked(session, now);
                if (!session.audioChunks.isEmpty()) {
                    byte[] chunk = session.audioChunks.removeFirst();
                    session.audioBytes -= chunk.length;
                    AudioPull pull = new AudioPull();
                    pull.data = chunk;
                    pull.status = session.status;
                    pull.error = session.error;
                    return pull;
                }
                if (session.isTerminal()) {
                    AudioPull pull = new AudioPull();
                    pull.status = session.status;
                    pull.error = session.error;
                    return pull;
                }
                long left = deadline - now;
                if (left <= 0) {
                    AudioPull pull = new AudioPull();
                    pull.status = session.status;
                    pull.error = session.error;
                    return pull;
                }
                try {
                    session.lock.wait(Math.min(left, 500L));
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    AudioPull pull = new AudioPull();
                    pull.status = session.status;
                    return pull;
                }
            }
        }
    }

    public Map<String, Object> getDeviceCallState(String deviceSn, String callId) {
        CallSession session = requireDeviceCall(deviceSn, callId);
        long now = System.currentTimeMillis();
        synchronized (session.lock) {
            expireLocked(session, now);
            return viewLocked(session, now);
        }
    }

    public Map<String, Object> deviceEndCall(String deviceSn, String callId, String reason, String message) {
        CallSession session = requireDeviceCall(deviceSn, callId);
        long now = System.currentTimeMillis();
        Map<String, Object> data;
        synchronized (session.lock) {
            if (!session.isTerminal()) {
                boolean normalEnd = !StringUtils.hasText(reason) || "ended".equals(reason) || "normal".equals(reason);
                String finalReason = StringUtils.hasText(reason) ? reason : "ended";
                String finalMessage = StringUtils.hasText(message) ? message : (normalEnd ? null : "设备已结束通话");
                endLocked(session, now, normalEnd ? "ended" : "failed", finalMessage, finalReason);
            }
            data = viewLocked(session, now);
        }
        synchronized (incomingLock) {
            incomingLock.notifyAll();
        }
        return data;
    }

    // ------------------------------------------------------------------
    // 内部：会话状态
    // ------------------------------------------------------------------

    private CallSession findRingingCall(Long deviceId) {
        List<CallSession> matched = new ArrayList<>();
        for (CallSession session : calls.values()) {
            if ("ringing".equals(session.status) && Objects.equals(session.deviceId, deviceId)) {
                matched.add(session);
            }
        }
        matched.sort((a, b) -> Long.compare(b.createdAt, a.createdAt));
        return matched.isEmpty() ? null : matched.get(0);
    }

    private Map<String, Object> incomingView(CallSession session, long now) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("callId", session.callId);
        data.put("status", session.status);
        data.put("deviceId", session.deviceId);
        data.put("createdAt", session.createdAt);
        data.put("serverTime", now);
        return data;
    }

    private Map<String, Object> viewLocked(CallSession session, long now) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("callId", session.callId);
        data.put("status", session.status);
        data.put("error", session.error);
        data.put("endReason", session.endReason);
        data.put("deviceId", session.deviceId);
        data.put("deviceName", session.deviceName);
        data.put("createdAt", session.createdAt);
        data.put("acceptedAt", session.acceptedAt > 0 ? session.acceptedAt : null);
        data.put("endedAt", session.endedAt > 0 ? session.endedAt : null);
        data.put("frameSeq", session.frameSeq);
        data.put("lastFrameAt", session.frameAt > 0 ? session.frameAt : null);
        long base = session.acceptedAt > 0 ? session.acceptedAt : session.createdAt;
        long end = session.endedAt > 0 ? session.endedAt : now;
        // durationMs 保证为毫秒整数，便于手机端计时与断线重连后对齐
        data.put("durationMs", session.acceptedAt > 0 ? Math.max(0L, end - base) : 0L);
        data.put("serverTime", now);
        return data;
    }

    private void expireLocked(CallSession session, long now) {
        if (session.isTerminal()) {
            return;
        }
        if ("ringing".equals(session.status)) {
            if (now - session.createdAt > RING_TIMEOUT_MS) {
                endLocked(session, now, "failed", "设备未响应，请确认设备在线后重试", "ring_timeout");
            }
            return;
        }
        if ("active".equals(session.status)) {
            if (session.acceptedAt > 0 && now - session.acceptedAt > MAX_CALL_MS) {
                endLocked(session, now, "ended", null, "max_duration");
            } else if (now - session.lastPhoneAt > ACTIVE_IDLE_TIMEOUT_MS) {
                endLocked(session, now, "ended", null, "phone_idle");
            }
        }
    }

    private void endLocked(CallSession session, long now, String status, String error, String reason) {
        if (session.isTerminal()) {
            return;
        }
        session.status = status;
        session.error = error;
        session.endReason = reason;
        session.endedAt = now;
        session.audioChunks.clear();
        session.audioBytes = 0;
                session.lock.notifyAll();
        log.info("[call.end] callId={} status={} reason={}", session.callId, status, reason);
    }

    private void cleanupExpired(long now) {
        boolean removed = false;
        for (CallSession session : calls.values()) {
            synchronized (session.lock) {
                expireLocked(session, now);
            }
            if (session.isTerminal() && session.endedAt > 0 && now - session.endedAt > ENDED_RETAIN_MS) {
                calls.remove(session.callId, session);
                removed = true;
            }
        }
        if (removed) {
            synchronized (incomingLock) {
                incomingLock.notifyAll();
            }
        }
    }

    private CallSession requireUserCall(Long userId, String callId) {
        if (!StringUtils.hasText(callId)) {
            throw new IllegalArgumentException("callId required");
        }
        CallSession session = calls.get(callId);
        if (session == null) {
            throw new IllegalStateException("通话不存在或已结束");
        }
        if (!Objects.equals(session.userId, userId)) {
            throw new IllegalStateException("无权操作该通话");
        }
        return session;
    }

    private CallSession requireDeviceCall(String deviceSn, String callId) {
        if (!StringUtils.hasText(deviceSn) || !StringUtils.hasText(callId)) {
            throw new IllegalArgumentException("deviceSn and callId required");
        }
        CallSession session = calls.get(callId);
        if (session == null) {
            throw new IllegalStateException("通话不存在或已结束");
        }
        if (!Objects.equals(session.deviceSn, deviceSn.trim())) {
            throw new IllegalStateException("通话与设备不匹配");
        }
        return session;
    }

    private static final class CallSession {
        private final String callId;
        private final Long userId;
        private final Long deviceId;
        private final Long homeId;
        private final String deviceSn;
        private final String deviceName;
        private final long createdAt = System.currentTimeMillis();
        private final Object lock = new Object();

        private final Deque<byte[]> audioChunks = new ArrayDeque<>();
        private int audioBytes;

        private volatile String status = "ringing";
        private volatile String error;
        private volatile String endReason;
        private volatile long acceptedAt;
        private volatile long lastPhoneAt = System.currentTimeMillis();
        private volatile long endedAt;

        private volatile byte[] latestFrame;
        private volatile long frameSeq;
        private volatile long frameAt;

        private CallSession(String callId, Long userId, Long deviceId, Long homeId,
                            String deviceSn, String deviceName) {
            this.callId = callId;
            this.userId = userId;
            this.deviceId = deviceId;
            this.homeId = homeId;
            this.deviceSn = deviceSn;
            this.deviceName = deviceName;
        }

        private boolean isTerminal() {
            return "ended".equals(status) || "failed".equals(status);
        }
    }

    public static class FrameResult {
        private byte[] frame;
        private long frameSeq;
        private String status;
        private String error;

        public byte[] getFrame() {
            return frame;
        }

        public long getFrameSeq() {
            return frameSeq;
        }

        public String getStatus() {
            return status;
        }

        public String getError() {
            return error;
        }
    }

    public static class AudioPull {
        private byte[] data;
        private String status;
        private String error;

        public byte[] getData() {
            return data;
        }

        public String getStatus() {
            return status;
        }

        public String getError() {
            return error;
        }
    }
}
