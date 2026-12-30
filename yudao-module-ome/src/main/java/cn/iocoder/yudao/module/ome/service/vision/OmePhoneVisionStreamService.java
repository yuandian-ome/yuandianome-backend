package cn.iocoder.yudao.module.ome.service.vision;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ome.dal.dataobject.voice.OmeVoiceInteractionDO;
import cn.iocoder.yudao.module.ome.dal.mysql.voice.OmeVoiceInteractionMapper;
import cn.iocoder.yudao.module.ome.enums.OmeEventTopicConstants;
import cn.iocoder.yudao.module.ome.service.event.OmeDomainEventPublisher;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 手机端实时视频流识别：每个 WebSocket 会话对应一个 LiveStream，
 * 客户端持续推送相机帧，服务端用持久 Qwen Realtime 会话逐帧识别并实时回传结果。
 */
@Service
@Slf4j
public class OmePhoneVisionStreamService {

    private static final int MAX_FRAME_BASE64_LENGTH = 2 * 1024 * 1024;
    private static final Semaphore SESSION_SLOTS = new Semaphore(32);
    private static final ExecutorService FRAME_EXECUTOR = new ThreadPoolExecutor(
            4, 4, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(64), runnable -> {
                Thread thread = new Thread(runnable, "phone-vision-frame");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.AbortPolicy());

    @Resource
    private OmeVisionRecognitionService recognitionService;
    @Resource
    private OmeVoiceInteractionMapper voiceInteractionMapper;
    @Resource
    private OmeDomainEventPublisher eventPublisher;

    /** 连接空闲超过该时间且无任何入站消息（帧/ping）时回收；<=0 关闭回收。 */
    @Value("${ome.vision.phone-ws-idle-timeout-ms:240000}")
    private long wsIdleTimeoutMs;
    private final Set<LiveStream> activeStreams = ConcurrentHashMap.newKeySet();
    private ScheduledExecutorService idleReaper;

    @PostConstruct
    public void startIdleReaper() {
        idleReaper = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "ome-phone-ws-reaper");
            thread.setDaemon(true);
            return thread;
        });
        idleReaper.scheduleWithFixedDelay(this::reapIdleStreams, 30, 30, TimeUnit.SECONDS);
    }

    @PreDestroy
    public void stopIdleReaper() {
        if (idleReaper != null) {
            idleReaper.shutdownNow();
        }
    }

    private void reapIdleStreams() {
        if (wsIdleTimeoutMs <= 0) return;
        try {
            long now = System.currentTimeMillis();
            for (LiveStream stream : activeStreams) {
                long idle = now - stream.lastActivityAt;
                if (idle <= wsIdleTimeoutMs) continue;
                if (stream.lastActivityAt > now - wsIdleTimeoutMs) continue;
                log.info("[phoneVision.ws] closing idle socket user={} idle={}ms", stream.userId, idle);
                try {
                    stream.ws.close(CloseStatus.NORMAL.withReason("idle_timeout"));
                } catch (Exception ignored) {
                }
                stream.close();
            }
        } catch (Exception ex) {
            log.warn("[phoneVision.ws] idle reaper failed", ex);
        }
    }

    public LiveStream open(Long tenantId, Long userId, Long homeId, WebSocketSession ws) {
        if (!SESSION_SLOTS.tryAcquire()) {
            throw new IllegalStateException("too many active phone vision sessions");
        }
        LiveStream stream = new LiveStream(tenantId, userId, homeId, ws);
        activeStreams.add(stream);
        return stream;
    }

    public class LiveStream implements AutoCloseable {

        private final Long tenantId;
        private final Long userId;
        private final Long homeId;
        private final WebSocketSession ws;
        private final long startedAt = System.currentTimeMillis();
        private final AtomicReference<String> pendingFrame = new AtomicReference<>();
        private final AtomicBoolean workerRunning = new AtomicBoolean(false);
        private final AtomicBoolean finished = new AtomicBoolean(false);
        private final AtomicBoolean closed = new AtomicBoolean(false);

        private volatile OmeVisionRecognitionService.PhoneLiveSession qwen;
        private volatile Long interactionId;
        private volatile String persistedSummary = "";
        private volatile List<String> persistedItems = new ArrayList<>();
        private volatile boolean persistedHasFood = false;
        private volatile String lastResultKey = "";
        private volatile String lastError = "";
        /** 最近一次收到客户端消息（帧/ping）的时间 */
        public volatile long lastActivityAt = System.currentTimeMillis();

        private LiveStream(Long tenantId, Long userId, Long homeId, WebSocketSession ws) {
            this.tenantId = tenantId;
            this.userId = userId;
            this.homeId = homeId;
            this.ws = ws;
        }

        public void touch() {
            this.lastActivityAt = System.currentTimeMillis();
        }

        public Long getTenantId() {
            return tenantId;
        }

        public Long getUserId() {
            return userId;
        }

        public void submitFrame(String imageBase64) {
            if (closed.get() || finished.get() || imageBase64 == null) return;
            String frame = imageBase64.trim();
            if (frame.isEmpty()) return;
            if (frame.length() > MAX_FRAME_BASE64_LENGTH) {
                sendErrorOnce("画面数据过大，请降低拍摄清晰度");
                return;
            }
            pendingFrame.set(frame);
            scheduleWorker();
        }

        private void scheduleWorker() {
            if (closed.get() || finished.get()) return;
            if (!workerRunning.compareAndSet(false, true)) return;
            try {
                FRAME_EXECUTOR.execute(this::runWorker);
            } catch (Exception ex) {
                workerRunning.set(false);
                if (!closed.get()) {
                    if (ex instanceof RejectedExecutionException) {
                        sendErrorOnce("当前识别人数较多，请稍后重试");
                    } else {
                        log.debug("[phoneVision.stream] schedule failed", ex);
                    }
                }
            }
        }

        private void runWorker() {
            try {
                if (tenantId != null) TenantContextHolder.setTenantId(tenantId);
                while (!closed.get() && !finished.get()) {
                    String frame = pendingFrame.getAndSet(null);
                    if (frame == null) break;
                    try {
                        processFrame(frame);
                    } catch (Exception ex) {
                        log.warn("[phoneVision.stream][user {}] frame failed", userId, ex);
                        sendErrorOnce("识别失败，请稍后重试");
                    }
                }
            } finally {
                TenantContextHolder.clear();
                workerRunning.set(false);
                if (!closed.get() && !finished.get() && pendingFrame.get() != null) {
                    scheduleWorker();
                }
            }
        }

        private void processFrame(String frame) {
            Map<String, Object> result;
            try {
                OmeVisionRecognitionService.PhoneLiveSession session = qwen;
                if (session == null) {
                    session = recognitionService.openPhoneLiveSession();
                    qwen = session;
                }
                result = session.recognizeFrame(frame);
            } catch (Exception ex) {
                log.warn("[phoneVision.stream][user {}] recognize failed: {}", userId, ex.getMessage());
                OmeVisionRecognitionService.PhoneLiveSession session = qwen;
                qwen = null;
                if (session != null) {
                    try {
                        session.close();
                    } catch (Exception ignored) {
                    }
                }
                sendErrorOnce("识别服务暂时不可用，请稍后重试");
                return;
            }
            String status = String.valueOf(result.getOrDefault("status", "error"));
            String summary = str(result.get("summary"));
            List<String> items = toStringList(result.get("items"));
            if ("success".equals(status)) {
                if (summary.isEmpty()) {
                    summary = "识别到：" + String.join("、", items);
                }
                lastError = "";
                persistResult(true, summary, items);
                sendResult("success", true, items, summary);
            } else if ("no_food".equals(status)) {
                if (summary.isEmpty()) {
                    summary = "没有在当前画面看到明显的食材";
                }
                lastError = "";
                // 如果本会话已经识别到过食材，历史记录保留最近一次食材结果；
                // 否则记录当前“未看到食材”的提示，避免用户关闭后没有任何反馈。
                if (!persistedHasFood) {
                    persistResult(false, summary, items);
                }
                sendResult("no_food", false, items, summary);
            } else {
                String message = str(result.get("message"));
                sendErrorOnce(message.isEmpty() ? "识别失败，请稍后重试" : message);
            }
        }

        private void persistResult(boolean hasFood, String summary, List<String> items) {
            if (summary == null || summary.isEmpty()) return;
            List<String> safeItems = items == null ? List.of() : new ArrayList<>(items);
            if (hasFood == persistedHasFood
                    && summary.equals(persistedSummary)
                    && safeItems.equals(persistedItems)) {
                return;
            }
            if (!hasFood && persistedHasFood) return;
            persistedHasFood = hasFood;
            persistedSummary = summary;
            persistedItems = safeItems;
            int latency = (int) (System.currentTimeMillis() - startedAt);
            try {
                if (tenantId != null) TenantContextHolder.setTenantId(tenantId);
                if (interactionId == null) {
                    OmeVoiceInteractionDO row = OmeVoiceInteractionDO.builder()
                            .homeId(homeId)
                            .userId(userId)
                            .asrText("手机视频识别")
                            .intent("phone_vision")
                            .toolsJson("[\"phone_vision\"]")
                            .responseText(summary)
                            .result(hasFood ? "answered" : "no_food")
                            .latencyMs(latency)
                            .confirmed(false)
                            .build();
                    voiceInteractionMapper.insert(row);
                    interactionId = row.getId();
                    try {
                        eventPublisher.publish(OmeEventTopicConstants.VOICE_INTERACTION, null, Map.of(
                                "interactionId", row.getId(), "intent", "phone_vision"));
                    } catch (Exception ignored) {
                    }
                } else {
                    OmeVoiceInteractionDO update = new OmeVoiceInteractionDO();
                    update.setId(interactionId);
                    update.setResponseText(summary);
                    update.setResult(hasFood ? "answered" : "no_food");
                    update.setLatencyMs(latency);
                    voiceInteractionMapper.updateById(update);
                }
            } catch (Exception ex) {
                log.warn("[phoneVision.stream][user {}] persist failed: {}", userId, ex.getMessage());
            }
        }

        private void sendResult(String status, boolean hasFood, List<String> items, String summary) {
            String key = status + "|" + hasFood + "|" + summary + "|" + String.join("、", items);
            if (key.equals(lastResultKey)) return;
            lastResultKey = key;
            JsonObject out = new JsonObject();
            out.addProperty("type", "result");
            out.addProperty("status", status);
            out.addProperty("hasFood", hasFood);
            JsonArray arr = new JsonArray();
            if (items != null) {
                for (String item : items) arr.add(item);
            }
            out.add("items", arr);
            out.addProperty("summary", summary);
            out.addProperty("responseText", summary);
            out.addProperty("ts", System.currentTimeMillis());
            sendJson(out);
        }

        private void sendErrorOnce(String message) {
            if (message == null || message.isBlank()) return;
            if (message.equals(lastError)) return;
            lastError = message;
            JsonObject out = new JsonObject();
            out.addProperty("type", "error");
            out.addProperty("message", message);
            sendJson(out);
        }

        public void finish() {
            if (!finished.compareAndSet(false, true)) return;
            JsonObject out = new JsonObject();
            out.addProperty("type", "done");
            if (interactionId != null) {
                out.addProperty("interactionId", interactionId);
            }
            out.addProperty("responseText", persistedSummary == null ? "" : persistedSummary);
            out.addProperty("hasFood", persistedHasFood);
            JsonArray arr = new JsonArray();
            for (String item : persistedItems) arr.add(item);
            out.add("items", arr);
            out.addProperty("status", persistedHasFood ? "success" : (persistedSummary.isEmpty() ? "empty" : "no_food"));
            sendJson(out);
            close();
        }

        private void sendJson(JsonObject obj) {
            try {
                String json = obj.toString();
                synchronized (ws) {
                    if (ws.isOpen()) {
                        ws.sendMessage(new TextMessage(json));
                    }
                }
            } catch (Exception ex) {
                log.debug("[phoneVision.stream] send failed", ex);
            }
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) return;
            finished.set(true);
            activeStreams.remove(this);
            pendingFrame.set(null);
            SESSION_SLOTS.release();
            OmeVisionRecognitionService.PhoneLiveSession session = qwen;
            qwen = null;
            if (session != null) {
                try {
                    session.close();
                } catch (Exception ex) {
                    log.debug("[phoneVision.stream] close qwen failed", ex);
                }
            }
        }
    }

    public static Long parseLong(String value) {
        if (value == null) return null;
        try {
            return Long.valueOf(value.trim());
        } catch (Exception ex) {
            return null;
        }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private static List<String> toStringList(Object value) {
        List<String> out = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item == null) continue;
                String text = String.valueOf(item).trim();
                if (!text.isEmpty() && !out.contains(text)) out.add(text);
            }
        }
        return out;
    }
}
