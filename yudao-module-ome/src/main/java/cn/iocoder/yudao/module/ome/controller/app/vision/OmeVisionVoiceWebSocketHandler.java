package cn.iocoder.yudao.module.ome.controller.app.vision;

import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceAuthService;
import cn.iocoder.yudao.module.ome.service.vision.OmeVisionVoiceService;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Device voice session WebSocket.
 *
 * URL: /app-api/ome/vision/voice?deviceSn=...&sessionNo=...
 * Header: X-Ome-Device-Secret, tenant-id
 *
 * Inbound JSON:
 *   {"type":"observe","frames":[...5 base64 JPEG...],"actionHint":"put_in"}
 *   {"type":"audio","data":"<base64 PCM 16k mono 16bit>"}
 *   {"type":"audio_end"}
 *   {"type":"text_answer","text":"牛奶"}
 *   {"type":"end","reason":"door_closed"|"timeout"}
 * Outbound JSON: ready / question / audio / text_delta / candidate / answer_ack / ended /
 *                observe_retry / error
 *   observe_retry asks the device to recapture while the door stays open (soft outcome
 *   for direction_unknown / no_food instead of a fatal error).
 */
@Slf4j
public class OmeVisionVoiceWebSocketHandler extends TextWebSocketHandler {

    private static final String ATTR = "omeVisionVoice";
    private final OmeVisionVoiceService voiceService;
    private final OmeDeviceAuthService deviceAuthService;
    private final Gson gson = new Gson();
    /**
     * 每个连接一个单线程执行器：observe / audio_end / text_answer 会等待模型回复数十秒，
     * 放到独立线程按序执行，避免阻塞同一会话上的 end（关门）、abort、audio、ping 等控制消息。
     */
    private final Map<String, ExecutorService> workers = new ConcurrentHashMap<>();

    public OmeVisionVoiceWebSocketHandler(OmeVisionVoiceService voiceService,
                                          OmeDeviceAuthService deviceAuthService) {
        this.voiceService = voiceService;
        this.deviceAuthService = deviceAuthService;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        Map<String, String> qp = UriComponentsBuilder.fromUri(session.getUri()).build().getQueryParams().toSingleValueMap();
        String tenant = session.getHandshakeHeaders().getFirst("tenant-id");
        if (tenant == null || tenant.isBlank()) tenant = qp.get("tenant-id");
        if (tenant == null || tenant.isBlank()) {
            reject(session, "tenant-id required");
            return;
        }
        String deviceSn = qp.get("deviceSn");
        String sessionNo = qp.get("sessionNo");
        if (sessionNo == null || sessionNo.isBlank()) {
            reject(session, "sessionNo required");
            return;
        }
        String secret = session.getHandshakeHeaders().getFirst("X-Ome-Device-Secret");
        if (secret == null || secret.isBlank()) {
            reject(session, "X-Ome-Device-Secret header required");
            return;
        }
        try {
            TenantContextHolder.setTenantId(Long.valueOf(tenant));
            // 设备独立密钥校验需要查询 ome_device，必须在租户上下文内执行
            try {
                deviceAuthService.checkDeviceSecretBySn(deviceSn, secret);
            } catch (Exception authEx) {
                reject(session, "unauthorized");
                return;
            }
            OmeVisionVoiceService.LiveVoice live = voiceService.open(deviceSn, sessionNo, session);
            session.getAttributes().put(ATTR, live);
            workers.put(session.getId(), Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "ome-voice-ws-" + session.getId());
                thread.setDaemon(true);
                return thread;
            }));
        } catch (Exception ex) {
            log.warn("[vision.ws] open failed: {}", ex.getMessage());
            reject(session, ex.getMessage() == null ? "open failed" : ex.getMessage());
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        OmeVisionVoiceService.LiveVoice live = (OmeVisionVoiceService.LiveVoice) session.getAttributes().get(ATTR);
        if (live == null) {
            reject(session, "no live session");
            return;
        }
        live.touch();
        JsonObject msg;
        try {
            msg = JsonParser.parseString(message.getPayload()).getAsJsonObject();
        } catch (Exception ex) {
            sendError(session, "invalid JSON");
            return;
        }
        String type = msg.has("type") ? msg.get("type").getAsString() : "";
        try {
            TenantContextHolder.setTenantId(live.session.getTenantId());
            if (!live.helloDone && !"hello".equals(type)) {
                sendError(session, "hello required before '" + type + "'");
                return;
            }
            switch (type) {
                case "hello":
                    voiceService.hello(live, msg);
                    break;
                case "observe": {
                    String actionHint = msg.has("actionHint") && !msg.get("actionHint").isJsonNull()
                            ? msg.get("actionHint").getAsString() : null;
                    if (msg.has("video") && !msg.get("video").isJsonNull()
                            && !msg.get("video").getAsString().isBlank()) {
                        String video = msg.get("video").getAsString();
                        submitTask(session, live, "observeVideo",
                                () -> voiceService.observeVideo(live, video, actionHint));
                        break;
                    }
                    List<String> frames = readFrames(msg);
                    if (frames == null || frames.size() != 5) {
                        sendError(session, "observe needs exactly 5 frames");
                        return;
                    }
                    submitTask(session, live, "observe",
                            () -> voiceService.observe(live, frames, actionHint));
                    break;
                }
                case "audio":
                    if (msg.has("data")) voiceService.audio(live, msg.get("data").getAsString());
                    break;
                case "audio_end":
                    submitTask(session, live, "audioEnd", () -> voiceService.audioEnd(live));
                    break;
                case "text_answer":
                case "answer": {
                    String text = msg.has("text") && !msg.get("text").isJsonNull()
                            ? msg.get("text").getAsString()
                            : (msg.has("answer") && !msg.get("answer").isJsonNull()
                                    ? msg.get("answer").getAsString() : null);
                    if (text != null) {
                        submitTask(session, live, "textAnswer", () -> voiceService.textAnswer(live, text));
                    }
                    break;
                }
                case "end":
                    String reason = msg.has("reason") ? msg.get("reason").getAsString() : "door_closed";
                    voiceService.end(live, reason);
                    session.close(CloseStatus.NORMAL);
                    break;
                case "abort": {
                    Long candidateId = msg.has("candidateId") && !msg.get("candidateId").isJsonNull()
                            ? msg.get("candidateId").getAsLong() : null;
                    String abortReason = msg.has("reason") ? msg.get("reason").getAsString() : "user_cancel";
                    voiceService.abort(live, abortReason, candidateId);
                    break;
                }
                case "ping":
                    sendJson(session, "{\"type\":\"pong\"}");
                    break;
                default:
                    sendError(session, "unknown message type: " + type);
            }
        } catch (Exception ex) {
            log.warn("[vision.ws] message {} failed", type, ex);
            sendError(session, ex.getMessage() == null ? "message failed" : ex.getMessage());
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) {
        OmeVisionVoiceService.LiveVoice live =
                (OmeVisionVoiceService.LiveVoice) session.getAttributes().get(ATTR);
        if (live == null) return;
        live.touch();
        try {
            TenantContextHolder.setTenantId(live.session.getTenantId());
            if (!live.helloDone) {
                sendError(session, "hello required before audio");
                return;
            }
            byte[] bytes = new byte[message.getPayloadLength()];
            message.getPayload().get(bytes);
            voiceService.audioBytes(live, bytes);
        } catch (Exception ex) {
            log.warn("[vision.ws] binary audio failed", ex);
            sendError(session, ex.getMessage() == null ? "audio failed" : ex.getMessage());
        } finally {
            TenantContextHolder.clear();
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        shutdownWorker(session.getId());
        OmeVisionVoiceService.LiveVoice live = (OmeVisionVoiceService.LiveVoice) session.getAttributes().get(ATTR);
        voiceService.onSocketClosed(live);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        shutdownWorker(session.getId());
        OmeVisionVoiceService.LiveVoice live = (OmeVisionVoiceService.LiveVoice) session.getAttributes().get(ATTR);
        voiceService.onSocketClosed(live);
    }

    private void shutdownWorker(String sessionId) {
        ExecutorService worker = workers.remove(sessionId);
        if (worker != null) {
            worker.shutdownNow();
        }
    }

    private void submitTask(WebSocketSession session, OmeVisionVoiceService.LiveVoice live,
                            String type, Runnable action) {
        ExecutorService worker = workers.get(session.getId());
        if (worker == null || worker.isShutdown()) return;
        try {
            worker.execute(() -> {
                try {
                    TenantContextHolder.setTenantId(live.session.getTenantId());
                    action.run();
                } catch (Exception ex) {
                    log.warn("[vision.ws] async {} failed", type, ex);
                    sendError(session, type + " failed: "
                            + (ex.getMessage() == null ? "unknown" : ex.getMessage()));
                } finally {
                    TenantContextHolder.clear();
                }
            });
        } catch (Exception ex) {
            log.warn("[vision.ws] submit {} failed", type, ex);
        }
    }

    private List<String> readFrames(JsonObject msg) {
        if (!msg.has("frames") || !msg.get("frames").isJsonArray()) return null;
        JsonArray a = msg.getAsJsonArray("frames");
        List<String> list = new ArrayList<>();
        for (int i = 0; i < a.size(); i++) list.add(a.get(i).getAsString());
        return list;
    }

    private void reject(WebSocketSession session, String reason) {
        sendError(session, reason);
        try { session.close(CloseStatus.POLICY_VIOLATION.withReason("rejected")); } catch (Exception ignored) {}
    }

    private void sendError(WebSocketSession session, String message) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "error");
        o.addProperty("message", message);
        sendJson(session, gson.toJson(o));
    }

    private void sendJson(WebSocketSession session, String json) {
        try {
            synchronized (session) {
                if (session.isOpen()) session.sendMessage(new TextMessage(json));
            }
        } catch (Exception ignored) {}
    }
}
