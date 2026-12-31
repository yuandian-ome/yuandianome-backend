package cn.iocoder.yudao.module.ome.service.vision;

import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.inventory.OmeInventoryBeliefDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.observation.OmeObservationDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.session.OmeFridgeSessionDO;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.observation.OmeObservationMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.session.OmeFridgeSessionMapper;
import cn.iocoder.yudao.module.ome.enums.OmeSessionStatusEnum;
import cn.iocoder.yudao.module.ome.framework.config.OmeProperties;
import cn.iocoder.yudao.module.ome.service.clarify.OmeClarificationService;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceSettingService;
import cn.iocoder.yudao.module.ome.service.inventory.OmeInventoryBeliefService;
import com.alibaba.dashscope.audio.omni.OmniRealtimeAudioFormat;
import com.alibaba.dashscope.audio.omni.OmniRealtimeCallback;
import com.alibaba.dashscope.audio.omni.OmniRealtimeConfig;
import com.alibaba.dashscope.audio.omni.OmniRealtimeConversation;
import com.alibaba.dashscope.audio.omni.OmniRealtimeModality;
import com.alibaba.dashscope.audio.omni.OmniRealtimeParam;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Comparator;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Continuous, per-session voice conversation.
 *
 * One business sessionNo owns exactly one WebSocket and one long-lived Qwen
 * OmniRealtime conversation from start until end.  During the door-open
 * window "observe" frames are shown to that same Qwen conversation and the
 * model can ask a clarification question.  Nothing is written to the Ome
 * business tables until "end" finalizes the session.
 */
@Service
@Slf4j
public class OmeVisionVoiceService {

    private static final String FOLLOW_UP_QUESTION = "请把下面这句确认问题原样用中文语音说出来，只问这一句，不要补充解释，然后等待用户回答：\n";
    private static final String ANSWER_INSTRUCTION = "用户已回答刚确认的问题。必须调用 resolve_food_clarification 工具，不能只用语音回复；"
            + "confirmed=true 表示确认或用户给出了正确名称/数量，confirmed=false 表示否认或不知道。"
            + "若有用户纠正，请填 corrected_name / corrected_count / corrected_unit，并带上 clarification_id。"
            + "只有当用户明确说出“放进”或“拿出”时才填 corrected_action（put_in/take_out）；"
            + "corrected_action 必须是英文枚举值：放进填 put_in，拿出填 take_out，不能填中文；"
            + "用户没有明确说方向时不要猜、不要填 corrected_action。";
    private static final String RESOLVE_SPOKEN_ACK = "用户已确认后，请只说出“已确认”三个字，不要补充其他话。";
    private static final String QUESTION_SPOKEN_ACK = "请用一句很短的语音向用户确认已取消这次记录。不要多问。";

    private static final String VOICE_SYSTEM_INSTRUCTIONS = OmeVisionRecognitionService.SYSTEM_INSTRUCTIONS + """
            
            【语音会话规则】
            收到 record_food_event 的工具结果后：
            - status=committed：不要说话，不要生成任何后续回复；程序会静默记下结果。
            - status=need_confirmation：把返回的 question 原样用中文语音问出来，只问这一句，不要说“已记录”，不要编造，然后等待用户回答。

            用户回答确认问题时，必须调用 resolve_food_clarification，不能只用语音回复；即使打算取消也要调用并传 confirmed=false：
            - confirmed=true：用户确认，或给出了/纠正了名称、数量、单位；有纠正时填写 corrected_name / corrected_count / corrected_unit，不要编造用户没说的内容。
            - confirmed=false：用户说“不是”“不知道”“没听清”“不用记了”“算了”“别管”等且没有给出新名称；这是取消指令，不要编造 corrected_*。
            - corrected_action 只有在用户明确说出“放进”或“拿出”时才填写；值必须是英文枚举：放进填 put_in，拿出填 take_out（不能填中文）。用户没明确说方向时必须留空，不要猜。用户只回答了名称/数量、没回答方向时，仍然调用 confirmed=true 并只填名称/数量，系统会继续追问方向。

            如果工具返回 needs_clarification：把返回的 question 原样问出来，继续等待用户回答同一件事；不要重新开始，也不要丢失已确认的信息。
            如果工具返回 committed：只说出“已确认”，不要补充其他话。
            除非工具要求，不要闲聊、解释流程或补充猜测。
            """;

    @Value("${DASHSCOPE_API_KEY:}")
    private String apiKey;
    @Value("${ome.vision.qwen-url:wss://dashscope.aliyuncs.com/api-ws/v1/realtime}")
    private String qwenUrl;
    @Value("${ome.vision.ffmpeg:ffmpeg}")
    private String ffmpegPath;
    /** 连接空闲超过该时间且无任何入站消息（含 ping）时回收；<=0 关闭回收。 */
    @Value("${ome.vision.ws-idle-timeout-ms:240000}")
    private long wsIdleTimeoutMs;
    @Value("${ome.vision.cached-ack-enabled:true}")
    private boolean cachedAckEnabled;
    @Value("${ome.vision.frame-io-timeout-ms:2000}")
    private long frameIoTimeoutMs;

    @org.springframework.beans.factory.annotation.Autowired
    private OmeVisionRecognitionService recognitionService;
    @org.springframework.beans.factory.annotation.Autowired
    private OmeVisionFrameService visionFrameService;
    @org.springframework.beans.factory.annotation.Autowired
    private OmeDeviceMapper deviceMapper;
    @org.springframework.beans.factory.annotation.Autowired
    private OmeFridgeSessionMapper sessionMapper;
    @org.springframework.beans.factory.annotation.Autowired
    private OmeObservationMapper observationMapper;
    @org.springframework.beans.factory.annotation.Autowired
    private OmeInventoryBeliefService inventoryBeliefService;
    @org.springframework.beans.factory.annotation.Autowired
    private OmeClarificationService clarificationService;
    @org.springframework.beans.factory.annotation.Autowired
    private OmeProperties omeProperties;
    @org.springframework.beans.factory.annotation.Autowired
    private OmeDeviceSettingService deviceSettingService;

    private final Gson gson = new Gson();
    private final ConcurrentHashMap<String, LiveVoice> liveBySessionNo = new ConcurrentHashMap<>();
    private ScheduledExecutorService idleReaper;
    private final ExecutorService frameExecutor = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "ome-vision-frames");
        t.setDaemon(true);
        return t;
    });
    /** Fixed spoken acknowledgements pre-generated with the same Omni voice (24k mono PCM16). */
    private volatile byte[] ackConfirmedPcm;
    private volatile byte[] ackCancelledPcm;

    @PostConstruct
    public void startIdleReaper() {
        initVoiceResources();
        idleReaper = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "ome-voice-ws-reaper");
            thread.setDaemon(true);
            return thread;
        });
        idleReaper.scheduleWithFixedDelay(this::reapIdleConnections, 30, 30, TimeUnit.SECONDS);
    }

    @PreDestroy
    public void stopIdleReaper() {
        if (idleReaper != null) {
            idleReaper.shutdownNow();
        }
        frameExecutor.shutdownNow();
    }

    public void initVoiceResources() {
        ackConfirmedPcm = loadResource("voice/ack_confirmed.pcm");
        ackCancelledPcm = loadResource("voice/ack_cancelled.pcm");
        log.info("[vision.voice] cached ack pcm: confirmed={} bytes, cancelled={} bytes, enabled={}",
                ackConfirmedPcm == null ? -1 : ackConfirmedPcm.length,
                ackCancelledPcm == null ? -1 : ackCancelledPcm.length,
                cachedAckEnabled);
    }

    private byte[] loadResource(String name) {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(name)) {
            if (in == null) return null;
            byte[] data = in.readAllBytes();
            return data.length > 0 ? data : null;
        } catch (Exception ex) {
            log.warn("[vision.voice] could not load {}: {}", name, ex.toString());
            return null;
        }
    }

    private static long elapsedMs(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }

    private static void logTiming(LiveVoice live, String stage, long startNanos, String extra) {
        String sessionNo = live == null || live.session == null ? "-" : live.session.getSessionNo();
        log.info("[vision.timing][session {}] stage={} ms={}{}", sessionNo, stage, elapsedMs(startNanos),
                (extra == null || extra.isBlank()) ? "" : " " + extra);
    }

    private static void logTiming(LiveVoice live, String stage, long startNanos) {
        logTiming(live, stage, startNanos, "");
    }

    /** Push a pre-generated fixed acknowledgement; returns false if no cache is available. */
    private boolean sendCachedAck(LiveVoice live, long candidateId, boolean confirmed) {
        if (!cachedAckEnabled) return false;
        byte[] pcm = confirmed ? ackConfirmedPcm : ackCancelledPcm;
        if (pcm == null || pcm.length == 0) return false;
        long t0 = System.nanoTime();
        sendSpeakStart(live, "ack", candidateId);
        int chunk = 3840; // 40 ms @ 24 kHz mono PCM16, keeps device aplay streaming smooth
        for (int off = 0; off < pcm.length; off += chunk) {
            sendBinary(live, Arrays.copyOfRange(pcm, off, Math.min(pcm.length, off + chunk)));
        }
        sendSpeakDone(live, "ack", candidateId);
        logTiming(live, "cached_ack", t0, "confirmed=" + confirmed + " bytes=" + pcm.length);
        return true;
    }

    private void reapIdleConnections() {
        if (wsIdleTimeoutMs <= 0) return;
        try {
            long now = System.currentTimeMillis();
            for (LiveVoice live : liveBySessionNo.values()) {
                long idle = now - live.lastActivityAt;
                if (idle <= wsIdleTimeoutMs) continue;
                if (live.lastActivityAt > now - wsIdleTimeoutMs) continue;
                log.info("[voice.ws] closing idle socket session={} idle={}ms",
                        live.session.getSessionNo(), idle);
                onSocketClosed(live);
                closeQuietly(live.socket, CloseStatus.NORMAL);
            }
        } catch (Exception ex) {
            log.warn("[voice.ws] idle reaper failed", ex);
        }
    }

    // ------------------------------------------------------------------
    // Public session lifecycle
    // ------------------------------------------------------------------

    public LiveVoice open(String deviceSn, String sessionNo, WebSocketSession socket) throws Exception {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("DASHSCOPE_API_KEY is not configured");
        }
        OmeFridgeSessionDO session = sessionMapper.selectBySessionNo(sessionNo.trim());
        if (session == null) {
            throw new IllegalArgumentException("voice session not found");
        }
        OmeDeviceDO device = (deviceSn == null || deviceSn.isBlank())
                ? deviceMapper.selectById(session.getDeviceId())
                : deviceMapper.selectBoundBySn(deviceSn.trim());
        if (device == null) {
            throw new IllegalArgumentException("device not found or not bound");
        }
        if (!session.getDeviceId().equals(device.getId())) {
            throw new IllegalArgumentException("voice session not found for this device");
        }
        if (!deviceSettingService.isImageConsentEnabled(device.getId())) {
            throw new IllegalStateException("已关闭开关门时识别食材，无法开始识别");
        }
        if (!OmeSessionStatusEnum.CAPTURING.getStatus().equals(session.getStatus())) {
            throw new IllegalStateException("session is not CAPTURING: " + session.getStatus());
        }
        LiveVoice live = new LiveVoice(device, session, socket);
        connectQwen(live);
        LiveVoice old = liveBySessionNo.put(session.getSessionNo(), live);
        if (old != null && old != live) {
            old.ended = true;
            closeQwen(old);
            sendError(old, "session reconnected elsewhere");
            closeQuietly(old.socket, CloseStatus.NORMAL);
        }
        return live;
    }

    public void hello(LiveVoice live, JsonObject hello) {
        synchronized (live.lock) {
            if (live.helloDone) {
                sendError(live, "hello already received");
                return;
            }
            int version = hello.has("protocolVersion") && !hello.get("protocolVersion").isJsonNull()
                    ? hello.get("protocolVersion").getAsInt() : 0;
            if (version != 1) {
                sendError(live, "unsupported protocolVersion: " + version);
                return;
            }
            live.helloDone = true;
            JsonObject input = obj("format", "pcm_s16le", "sampleRate", 16000, "channels", 1, "frameMs", 60);
            JsonObject output = obj("format", "pcm_s16le", "sampleRate", 24000, "channels", 1);
            JsonObject ready = obj("type", "ready", "protocolVersion", 1,
                    "sessionNo", live.session.getSessionNo());
            ready.add("audio", obj("input", input, "output", output));
            sendJson(live, ready);
        }
    }

    public LiveVoice getLive(String sessionNo) {
        return sessionNo == null ? null : liveBySessionNo.get(sessionNo);
    }

    public void onSocketClosed(LiveVoice live) {
        if (live == null) return;
        synchronized (live.lock) {
            if (live.ended) return;
            live.ended = true;
            liveBySessionNo.remove(live.session.getSessionNo(), live);
        }
        closeQwen(live);
    }

    /** HTTP /vision/end fallback: no frames, finalize only the observed candidates. */
    public Map<String, Object> endBySessionNo(String sessionNo, String reason) {
        LiveVoice live = liveBySessionNo.get(sessionNo);
        if (live == null) throw new IllegalStateException("no active voice session; connect webSocket first or use legacy frames");
        Map<String, Object> end = end(live, reason);
        closeQuietly(live.socket, CloseStatus.NORMAL);
        return end;
    }

    public Map<String, Object> end(LiveVoice live, String reason) {
        List<Candidate> candidates;
        synchronized (live.lock) {
            if (live.ended || live.ending) {
                Map<String, Object> dup = new LinkedHashMap<>();
                dup.put("status", "duplicate");
                dup.put("sessionNo", live.session.getSessionNo());
                return dup;
            }
            live.ending = true;
            candidates = new ArrayList<>(live.candidates);
        }
        try {
            // The only place Ome business observations/beliefs are written.
            List<Map<String, Object>> written = new ArrayList<>();
            for (Candidate c : candidates) {
                if ("cancelled".equals(c.state)) continue;
                if (c.frameFuture != null) {
                    try {
                        List<Long> ids = c.frameFuture.get(frameIoTimeoutMs, TimeUnit.MILLISECONDS);
                        if (ids != null && !ids.isEmpty()) {
                            boolean linkedLate = false;
                            for (Long id : ids) {
                                if (id != null && !c.frameAssetIds.contains(id)) {
                                    c.frameAssetIds.add(id);
                                    linkedLate = true;
                                }
                            }
                            if (linkedLate) visionFrameService.linkCandidate(ids, c.id);
                        }
                    } catch (Exception ex) {
                        log.warn("[vision.frames][session {}] wait before end failed: {}",
                                live.session.getSessionNo(), ex.toString());
                    }
                }
                boolean committed = "committed".equals(c.state) || "confirmed".equals(c.state)
                        || Boolean.TRUE.equals(c.result.get("verified"));
                String name = str(c.result.get("name"));
                String displayName = name.isBlank() ? "待确认物品" : name;
                int confidence = committed ? omeProperties.getConfidence().getHigh()
                        : (name.isBlank() ? Math.max(0, omeProperties.getConfidence().getMid() - 1)
                        : Math.max(0, omeProperties.getConfidence().getHigh() - 1));
                Map<String, Object> snapshot = new LinkedHashMap<>(c.result);
                snapshot.put("status", committed ? "committed" : "need_confirmation");
                snapshot.put("directionHint", c.actionHint);

                OmeObservationDO observation = OmeObservationDO.builder()
                        .sessionId(live.session.getId())
                        .deviceId(live.session.getDeviceId())
                        .zone(live.session.getZone())
                        .type("detect")
                        .name(displayName)
                        .confidence(confidence)
                        .rawJson(gson.toJson(snapshot))
                        .modelVersion(OmeVisionRecognitionService.MODEL)
                        .build();
                observationMapper.insert(observation);
                OmeInventoryBeliefDO belief = inventoryBeliefService.applyObservation(observation);
                clarificationService.maybeCreateFromObservation(observation, belief);

                Map<String, Object> w = new LinkedHashMap<>();
                w.put("candidateId", c.id);
                w.put("frameAssetIds", new ArrayList<>(c.frameAssetIds));
                w.put("observationId", observation.getId());
                w.put("beliefId", belief == null ? null : belief.getId());
                w.put("name", name);
                w.put("status", committed ? "committed" : "need_confirmation");
                w.put("confidence", confidence);
                written.add(w);
            }

            OmeFridgeSessionDO done = new OmeFridgeSessionDO();
            done.setId(live.session.getId());
            done.setStatus(OmeSessionStatusEnum.DONE.getStatus());
            done.setClosedAt(LocalDateTime.now());
            done.setModelVersion(OmeVisionRecognitionService.MODEL);
            sessionMapper.updateById(done);

            synchronized (live.lock) {
                live.ended = true;
                live.ending = false;
            }
            liveBySessionNo.remove(live.session.getSessionNo(), live);
            closeQwen(live);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("sessionNo", live.session.getSessionNo());
            data.put("status", OmeSessionStatusEnum.DONE.getStatus());
            data.put("reason", reason == null ? "unknown" : reason);
            data.put("written", written);
            JsonObject ended = gson.toJsonTree(data).getAsJsonObject();
            ended.addProperty("type", "ended");
            sendJson(live, ended);
            return data;
        } finally {
            synchronized (live.lock) {
                live.ending = false;
            }
        }
    }

    // ------------------------------------------------------------------
    // During-session messages
    // ------------------------------------------------------------------

    public void observe(LiveVoice live, List<String> frames, String inputActionHint) {
        synchronized (live.lock) {
            if (live.ended || live.ending) return;
            if (live.awaiting != null) {
                sendError(live, "还有待回答的问题，请先回答或 /vision/answer 后再发送下一帧");
                return;
            }
        }
        if (!deviceSettingService.isImageConsentEnabled(live.device.getId())) {
            sendError(live, "已关闭开关门时识别食材，无法识别画面");
            return;
        }
        long tObserve = System.nanoTime();
        try {
            long tStage = System.nanoTime();
            List<BufferedImage> decoded = recognitionService.decodeFrames(frames);
            logTiming(live, "decode_frames", tStage, "frames=" + decoded.size());
            tStage = System.nanoTime();
            OmeVisionRecognitionService.Direction d = recognitionService.estimateDirectionFromPositionsDecoded(decoded);
            logTiming(live, "direction", tStage, "hint=" + d.hint + " dx=" + d.dx
                    + " motion=" + String.format(java.util.Locale.ROOT, "%.4f", d.motion));
            String hint = d.hint;
            if (hint == null && inputActionHint != null
                    && ("put_in".equals(inputActionHint) || "take_out".equals(inputActionHint))) {
                hint = inputActionHint;
            }
            boolean directionUncertain = false;
            if (hint == null) {
                if (d.motion >= 0.008) {
                    // There is a real visible action (e.g. lifting/placing vertically);
                    // don't drop it: let Qwen identify the item and infer/ask direction.
                    directionUncertain = true;
                    logTiming(live, "direction_uncertain", tObserve, "motion=" + d.motion);
                } else {
                    logTiming(live, "observe_retry", tObserve, "reason=direction_unknown dx=" + d.dx
                            + " motion=" + d.motion);
                    sendObserveRetry(live, "direction_unknown", "没看清左右方向，请再放一次或拿一次");
                    return;
                }
            }
            tStage = System.nanoTime();
            String sheet = recognitionService.makeContactSheetDecoded(decoded);
            logTiming(live, "contact_sheet", tStage);
            if (sheet == null) {
                logTiming(live, "observe_retry", tObserve, "reason=bad_frames");
                sendObserveRetry(live, "bad_frames", "画面无法解析，请重新观察");
                return;
            }
            // 上传抽帧和等待模型回复都要几秒到几十秒，不能占用 live.lock，
            // 否则同一连接上的 audio / abort / end 会被整段阻塞。
            // 帧入库改为异步，不阻塞 Qwen 识别；候选创建后补链，end() 写库前最多等 frameIoTimeoutMs。
            long tFrames = System.nanoTime();
            CompletableFuture<List<Long>> frameFuture = CompletableFuture.supplyAsync(
                    () -> visionFrameService.recordFrames(live.session, frames), frameExecutor);
            frameFuture.whenComplete((ids, ex) -> {
                if (ex != null) {
                    log.warn("[vision.frames][session {}] async record failed: {}",
                            live.session.getSessionNo(), ex.toString());
                } else {
                    logTiming(live, "record_frames_async", tFrames, "count=" + (ids == null ? 0 : ids.size()));
                }
            });

            long tQwen = System.nanoTime();
            live.conversation.appendAudio(Base64.getEncoder().encodeToString(new byte[32000]));
            live.conversation.appendVideo(sheet);
            live.conversation.commit();
            ActiveTurn turn = awaitTurn(live, buildObserveTrigger(hint, directionUncertain),
                    Collections.singletonList(OmniRealtimeModality.TEXT), 75);
            logTiming(live, "round1_recognize", tQwen);

            JsonObject recordCall = findCall(turn, "record_food_event");
            if (recordCall == null) {
                log.info("[voice.nocall][session {}] text={}", live.session.getSessionNo(),
                        abbreviate(turn.text.toString(), 300));
                logTiming(live, "observe_retry", tObserve, "reason=no_food detail=no_tool_call");
                sendObserveRetry(live, "no_food", "没看清物品，请把物品对着镜头再试一次");
                return;
            }
            JsonObject args = parseArgs(recordCall);
            log.info("[voice.tool][session {}] record_food_event args={}",
                    live.session.getSessionNo(), args);
            Map<String, Object> result = recognitionService.normalizeToolResult(args, hint);
            String status = str(result.get("status"));
            if (Boolean.TRUE.equals(result.get("packaging_only"))) {
                logTiming(live, "packaging_only", tObserve);
            }
            if (directionUncertain) {
                if ("error".equals(status)) {
                    logTiming(live, "observe_retry", tObserve, "reason=no_food detail=invalid_action");
                    sendObserveRetry(live, "no_food", "没看清物品，请把物品对着镜头再试一次");
                    return;
                }
                String modelAction = str(result.get("action"));
                if ("put_in".equals(modelAction) || "take_out".equals(modelAction)) {
                    // Program couldn't judge horizontal movement; accept Qwen's temporal judgement.
                    result.put("direction_uncertain", false);
                    result.put("direction_source", "qwen_visual");
                    logTiming(live, "direction_qwen", tObserve, "action=" + modelAction);
                } else if ("committed".equals(status) || "need_confirmation".equals(status)) {
                    result.put("direction_uncertain", true);
                    result.put("direction_source", "unknown");
                    result.put("action", "unknown");
                    result.put("status", "need_confirmation");
                    result.put("verified", false);
                    status = "need_confirmation";
                }
            }
            if (!"committed".equals(status) && !"need_confirmation".equals(status)) {
                sendFunctionOutput(live, recordCall, result);
                if ("no_visible_change".equals(status)) {
                    logTiming(live, "observe_retry", tObserve, "reason=no_food detail=no_visible_change");
                    sendObserveRetry(live, "no_food", "没看清物品，请把物品对着镜头再试一次");
                    return;
                }
                sendError(live, "recognition returned " + status);
                return;
            }
            Candidate c = new Candidate(live.nextCandidateId.getAndIncrement(), result, hint);
            c.frameFuture = frameFuture;
            if (frameFuture != null) {
                frameFuture.thenAccept(ids -> {
                    if (ids == null || ids.isEmpty()) return;
                    c.frameAssetIds.addAll(ids);
                    visionFrameService.linkCandidate(ids, c.id);
                });
            }
            if ("committed".equals(status)) {
                synchronized (live.lock) {
                    if (live.ended || live.ending) return;
                    c.state = "committed";
                    live.candidates.add(c);
                }
                sendFunctionOutput(live, recordCall, result);
                sendCandidate(live, c);
                logTiming(live, "observe_total", tObserve, "status=committed");
                resetQwenConversation(live);
                return;
            }

            c.state = "awaiting_confirmation";
            c.question = makeQuestion(result);
            boolean voiceConsent = deviceSettingService.isVoiceConsentEnabled(live.device.getId());
            synchronized (live.lock) {
                if (live.ended || live.ending) return;
                live.candidates.add(c);
                if (voiceConsent) {
                    live.awaiting = c;
                }
            }
            Map<String, Object> toolOut = new LinkedHashMap<>(result);
            toolOut.put("question", c.question);
            toolOut.put("clarification_id", c.id);
            sendFunctionOutput(live, recordCall, toolOut);

            JsonObject questionEvent = obj("type", "question", "candidateId", c.id,
                    "status", "need_confirmation", "question", c.question);
            sendJson(live, questionEvent);

            long tSpeak = System.nanoTime();
            sendSpeakStart(live, "question", c.id);
            awaitTurn(live, FOLLOW_UP_QUESTION + c.question,
                    Arrays.asList(OmniRealtimeModality.AUDIO, OmniRealtimeModality.TEXT), 45);
            logTiming(live, "question_speak", tSpeak);
            sendSpeakDone(live, "question", c.id);
            if (!voiceConsent) {
                // 未授权语音上云解析：不等待、也不解析用户录音，候选保持待确认由 App 端确认
                sendJson(live, obj("type", "answer_done", "candidateId", c.id,
                        "status", "voice_consent_off"));
            }
            logTiming(live, "observe_total", tObserve, "status=need_confirmation");
            } catch (Exception ex) {
                log.warn("[voice.observe][session {}] failed", live.session.getId(), ex);
                sendError(live, "observe failed: " + rootMessage(ex));
            }
    }
    public void observeVideo(LiveVoice live, String videoBase64, String inputActionHint) {
        synchronized (live.lock) {
            if (live.ended || live.ending) return;
            if (live.awaiting != null) {
                sendError(live, "还有待回答的问题，请先回答或 /vision/answer 后再发送下一帧");
                return;
            }
        }
        if (!deviceSettingService.isImageConsentEnabled(live.device.getId())) {
            sendError(live, "已关闭开关门时识别食材，无法识别画面");
            return;
        }
        try {
            long tExtract = System.nanoTime();
            List<String> frames = extractFiveFrames(videoBase64);
            logTiming(live, "extract_frames", tExtract, "frames=" + frames.size());
            observe(live, frames, inputActionHint);
        } catch (Exception ex) {
            log.warn("[voice.observeVideo][session {}] failed", live.session.getId(), ex);
            sendError(live, "observe video failed: " + rootMessage(ex));
        }
    }

    private List<String> extractFiveFrames(String videoBase64) throws Exception {
        if (videoBase64 == null || videoBase64.isBlank()) {
            throw new IllegalStateException("video is empty");
        }
        String raw = videoBase64.trim();
        if (raw.startsWith("data:") && raw.contains(",")) raw = raw.substring(raw.indexOf(',') + 1);
        if (raw.length() > 16 * 1024 * 1024) {
            throw new IllegalStateException("video base64 is too large (max ~16MB)");
        }
        byte[] video;
        try {
            video = Base64.getMimeDecoder().decode(raw);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("video is not valid base64");
        }
        Path dir = Files.createTempDirectory("ome-vision-video-");
        try {
            Path input = dir.resolve("input.bin");
            Files.write(input, video);
            Path pattern = dir.resolve("frame_%d.jpg");
            Path logFile = dir.resolve("ffmpeg.log");
            ProcessBuilder pb = new ProcessBuilder(ffmpegPath, "-hide_banner", "-nostdin",
                    "-loglevel", "error", "-i", input.toString(), "-an",
                    "-vf", "fps=4,scale=640:-2", "-frames:v", "60", "-q:v", "3",
                    "-y", pattern.toString());
            pb.redirectErrorStream(true);
            pb.redirectOutput(logFile.toFile());
            Process process = pb.start();
            boolean finished = process.waitFor(30, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IllegalStateException("server ffmpeg timed out");
            }
            String log = Files.exists(logFile) ? Files.readString(logFile, StandardCharsets.UTF_8) : "";
            if (process.exitValue() != 0) {
                throw new IllegalStateException("server ffmpeg failed: " + log.substring(Math.max(0, log.length() - 500)));
            }
            List<Path> files;
            try (var walk = Files.walk(dir)) {
                files = walk.filter(p -> p.getFileName().toString().matches("frame_\\d+\\.jpg"))
                        .sorted(Comparator.comparingInt(OmeVisionVoiceService::frameIndex)).toList();
            }
            if (files.isEmpty()) {
                throw new IllegalStateException("server ffmpeg produced no frames: " + log);
            }
            // ffmpeg 已按 4fps 解码整段视频（不再只取前 5 帧≈前 1 秒），
            // 这里从全部帧中均匀取 5 帧，保证动作发生在片段后半段时也能被看到。
            List<Path> picked = pickUniformFrames(files, 5);
            List<String> frames = new ArrayList<>();
            for (Path f : picked) frames.add(Base64.getEncoder().encodeToString(Files.readAllBytes(f)));
            return frames;
        } finally {
            try (var walk = Files.walk(dir)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (Exception ignored) {}
                });
            } catch (Exception ignored) {}
        }
    }

    private static int frameIndex(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        try {
            return Integer.parseInt(name.substring("frame_".length(), dot));
        } catch (Exception ex) {
            return Integer.MAX_VALUE;
        }
    }

    private static List<Path> pickUniformFrames(List<Path> all, int want) {
        List<Path> picked = new ArrayList<>(want);
        if (all.size() >= want) {
            for (int i = 0; i < want; i++) {
                int idx = (int) Math.round(i * (all.size() - 1) / (double) (want - 1));
                picked.add(all.get(idx));
            }
        } else {
            picked.addAll(all);
            while (picked.size() < want) picked.add(all.get(all.size() - 1));
        }
        return picked;
    }

    public void audio(LiveVoice live, String base64Pcm) {
        synchronized (live.lock) {
            if (live.ended || live.ending) return;
            if (live.awaiting == null) {
                sendError(live, "当前没有待回答的问题");
                return;
            }
        }
        if (!deviceSettingService.isVoiceConsentEnabled(live.device.getId())) {
            sendError(live, "已关闭语音上云解析，无法解析录音");
            return;
        }
        if (base64Pcm == null || base64Pcm.isBlank()) return;
        synchronized (live.lock) {
            if (live.ended || live.ending || live.awaiting == null) return;
            live.conversation.appendAudio(base64Pcm);
            live.receivedAudio = true;
        }
    }

    public void audioBytes(LiveVoice live, byte[] pcm) {
        synchronized (live.lock) {
            if (live.ended || live.ending) return;
            if (live.awaiting == null) {
                sendError(live, "当前没有待回答的问题");
                return;
            }
        }
        if (!deviceSettingService.isVoiceConsentEnabled(live.device.getId())) {
            sendError(live, "已关闭语音上云解析，无法解析录音");
            return;
        }
        if (pcm == null || pcm.length == 0) return;
        synchronized (live.lock) {
            if (live.ended || live.ending || live.awaiting == null) return;
            live.conversation.appendAudio(Base64.getEncoder().encodeToString(pcm));
            live.receivedAudio = true;
        }
    }

    public void abort(LiveVoice live, String reason, Long candidateId) {
        synchronized (live.lock) {
            if (live.ended || live.ending) return;
            Candidate target = null;
            if (candidateId != null) {
                for (Candidate c : live.candidates) {
                    if (c.id == candidateId) { target = c; break; }
                }
                if (target == null) {
                    sendError(live, "candidate not found: " + candidateId);
                    return;
                }
            } else {
                target = live.awaiting;
            }
            if (target == null) {
                sendError(live, "当前没有待取消的候选");
                return;
            }
            target.state = "cancelled";
            if (live.awaiting == target) {
                live.awaiting = null;
                live.receivedAudio = false;
            }
            sendJson(live, obj("type", "aborted", "candidateId", target.id,
                    "status", "cancelled", "reason", reason == null ? "user_cancel" : reason));
        }
    }

    public void audioEnd(LiveVoice live) {
        synchronized (live.lock) {
            if (live.ended || live.ending || live.awaiting == null) return;
        }
        if (!deviceSettingService.isVoiceConsentEnabled(live.device.getId())) {
            sendError(live, "已关闭语音上云解析，无法解析录音");
            return;
        }
        synchronized (live.lock) {
            if (live.ended || live.ending || live.awaiting == null) return;
            if (!live.receivedAudio) {
                sendError(live, "没有收到音频，请先发送 type=audio 的 PCM 数据");
                return;
            }
            live.receivedAudio = false;
        }
        try {
            live.conversation.commit();
            resolveUserAnswer(live);
        } catch (Exception ex) {
            log.warn("[voice.audioEnd][session {}] failed", live.session.getId(), ex);
            sendError(live, "audio answer failed: " + rootMessage(ex));
        }
    }

    public void textAnswer(LiveVoice live, String text) {
        synchronized (live.lock) {
            if (live.ended || live.ending) return;
            if (live.awaiting == null) {
                sendError(live, "当前没有待回答的问题");
                return;
            }
        }
        if (!deviceSettingService.isVoiceConsentEnabled(live.device.getId())) {
            sendError(live, "已关闭语音上云解析，无法解析回答");
            return;
        }
        if (text == null || text.isBlank()) return;
        try {
            JsonObject content = new JsonObject();
            content.addProperty("type", "input_text");
            content.addProperty("text", text);
            JsonObject item = new JsonObject();
            item.addProperty("type", "message");
            item.addProperty("role", "user");
            item.add("content", new com.google.gson.JsonArray());
            item.getAsJsonArray("content").add(content);
            live.conversation.createItem(item);
            resolveUserAnswer(live);
        } catch (Exception ex) {
            log.warn("[voice.textAnswer][session {}] failed", live.session.getId(), ex);
            sendError(live, "text answer failed: " + rootMessage(ex));
        }
    }

    private void resolveUserAnswer(LiveVoice live) throws Exception {
        Candidate c = live.awaiting;
        if (c == null) return;
        long tResolve = System.nanoTime();
        ActiveTurn turn = awaitTurn(live, ANSWER_INSTRUCTION + " clarification_id=" + c.id,
                Collections.singletonList(OmniRealtimeModality.TEXT), 90);
        logTiming(live, "round3_resolve", tResolve);
        JsonObject call = findCall(turn, "resolve_food_clarification");
        if (call == null) {
            log.info("[voice.nocall][session {}] resolve text={}", live.session.getSessionNo(),
                    abbreviate(turn.text.toString(), 300));
            sendError(live, "Qwen 没有调用 resolve_food_clarification");
            return;
        }
        JsonObject args = parseArgs(call);
        boolean confirmed = args.has("confirmed") && !args.get("confirmed").isJsonNull()
                && args.get("confirmed").getAsBoolean();
        if (!confirmed) {
            synchronized (live.lock) {
                c.state = "cancelled";
                if (live.awaiting == c) live.awaiting = null;
                live.receivedAudio = false;
            }
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "cancelled");
            out.put("summary", "已取消这次记录。");
            sendFunctionOutput(live, call, out);
            sendJson(live, obj("type", "answer_ack", "candidateId", c.id, "status", "cancelled"));
            if (!sendCachedAck(live, c.id, false)) {
                sendSpeakStart(live, "ack", c.id);
                long tAck = System.nanoTime();
                awaitTurn(live, QUESTION_SPOKEN_ACK, Arrays.asList(OmniRealtimeModality.AUDIO, OmniRealtimeModality.TEXT), 45);
                logTiming(live, "ack_voice", tAck, "cached=false");
                sendSpeakDone(live, "ack", c.id);
            }
            sendJson(live, obj("type", "answer_done", "candidateId", c.id));
            resetQwenConversation(live);
            return;
        }
        String correctedActionRaw = firstArg(args, "corrected_action", "correctedAction", "action", "direction");
        String correctedAction = normalizeActionValue(correctedActionRaw);
        log.info("[voice.resolve][session {}] candidate={} confirmed={} args={} action={}",
                live.session.getSessionNo(), c.id, confirmed, args, correctedAction);
        if (correctedAction != null) {
            c.result.put("action", correctedAction);
            c.result.put("direction_uncertain", false);
        }
        String corrected = args.has("corrected_name") ? cleanUserValue(str(args.get("corrected_name"))) : "";
        if (!corrected.isBlank()) {
            c.result.put("name", corrected);
            c.result.put("name_source", "user_confirmation");
        }
        if (args.has("corrected_count") && !args.get("corrected_count").isJsonNull()) {
            try {
                JsonElement ce = args.get("corrected_count");
                int n = ce.getAsJsonPrimitive().isNumber() ? ce.getAsInt()
                        : Integer.parseInt(cleanUserValue(ce.getAsString()));
                c.result.put("count", n);
            } catch (Exception ignored) {}
        }
        if (args.has("corrected_unit")) {
            String u = cleanUserValue(str(args.get("corrected_unit")));
            if (!u.isBlank()) c.result.put("unit", u);
        }
        String currentName = str(c.result.get("name"));
        boolean stillPackaging = Boolean.TRUE.equals(c.result.get("packaging_only"))
                && OmeVisionRecognitionService.isPackagingName(currentName);
        if (currentName.isBlank() || stillPackaging) {
            if (stillPackaging) {
                // User only repeated the packaging name; clear it and ask what's inside again.
                c.result.put("name", "");
                c.result.put("name_source", "unknown");
                c.question = makeQuestion(c.result);
            }
            // We still don't know the name; keep the same candidate awaiting and ask again.
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "needs_clarification");
            out.put("question", c.question);
            sendFunctionOutput(live, call, out);
            sendJson(live, obj("type", "question", "candidateId", c.id, "status", "need_confirmation", "question", c.question));
            long tRepeat = System.nanoTime();
            sendSpeakStart(live, "question", c.id);
            awaitTurn(live, FOLLOW_UP_QUESTION + c.question,
                    Arrays.asList(OmniRealtimeModality.AUDIO, OmniRealtimeModality.TEXT), 45);
            logTiming(live, "question_repeat_speak", tRepeat);
            sendSpeakDone(live, "question", c.id);
            return;
        }
        if (Boolean.TRUE.equals(c.result.get("packaging_only"))) {
            if (toInt(c.result.get("count")) == null) {
                String name = str(c.result.get("name"));
                String action = str(c.result.get("action"));
                String verb = "put_in".equals(action) ? "放进" : "拿出";
                String lead = Boolean.TRUE.equals(c.result.get("direction_uncertain"))
                        ? "你刚是放进冰箱还是拿出冰箱的" : "你刚" + verb + "冰箱的";
                String countQuestion = lead + name + "，有几个？";
                c.question = countQuestion;
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("status", "needs_clarification");
                out.put("question", countQuestion);
                sendFunctionOutput(live, call, out);
                sendJson(live, obj("type", "question", "candidateId", c.id,
                        "status", "need_confirmation", "question", countQuestion));
                long tRepeat = System.nanoTime();
                sendSpeakStart(live, "question", c.id);
                awaitTurn(live, FOLLOW_UP_QUESTION + countQuestion,
                        Arrays.asList(OmniRealtimeModality.AUDIO, OmniRealtimeModality.TEXT), 45);
                logTiming(live, "count_repeat_speak", tRepeat);
                sendSpeakDone(live, "question", c.id);
                return;
            }
            c.result.put("packaging_only", false);
        }
        if (Boolean.TRUE.equals(c.result.get("direction_uncertain"))) {
            String name = str(c.result.get("name"));
            String dirQuestion = name.isBlank()
                    ? "你刚是放进冰箱还是拿出冰箱？"
                    : "你刚" + name + "是放进冰箱还是拿出冰箱？";
            c.question = dirQuestion;
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "needs_clarification");
            out.put("question", dirQuestion);
            sendFunctionOutput(live, call, out);
            sendJson(live, obj("type", "question", "candidateId", c.id,
                    "status", "need_confirmation", "question", dirQuestion));
            long tRepeat = System.nanoTime();
            sendSpeakStart(live, "question", c.id);
            awaitTurn(live, FOLLOW_UP_QUESTION + dirQuestion,
                    Arrays.asList(OmniRealtimeModality.AUDIO, OmniRealtimeModality.TEXT), 45);
            logTiming(live, "direction_repeat_speak", tRepeat);
            sendSpeakDone(live, "question", c.id);
            return;
        }
        synchronized (live.lock) {
            c.state = "confirmed";
            c.result.put("status", "committed");
            c.result.put("verified", true);
            c.result.put("certain", true);
            if (live.awaiting == c) live.awaiting = null;
            live.receivedAudio = false;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "committed");
        out.put("summary", "已确认");
        sendFunctionOutput(live, call, out);
        sendJson(live, obj("type", "answer_ack", "candidateId", c.id, "status", "confirmed",
                "name", str(c.result.get("name")), "count", c.result.get("count"), "unit", c.result.get("unit")));
        if (!sendCachedAck(live, c.id, true)) {
            sendSpeakStart(live, "ack", c.id);
            long tAck = System.nanoTime();
            awaitTurn(live, RESOLVE_SPOKEN_ACK, Arrays.asList(OmniRealtimeModality.AUDIO, OmniRealtimeModality.TEXT), 45);
            logTiming(live, "ack_voice", tAck, "cached=false");
            sendSpeakDone(live, "ack", c.id);
        }
        sendJson(live, obj("type", "answer_done", "candidateId", c.id));
        resetQwenConversation(live);
    }

    // ------------------------------------------------------------------
    // Qwen connection / event plumbing
    // ------------------------------------------------------------------

    private void connectQwen(LiveVoice live) throws Exception {
        OmniRealtimeConversation conversation = buildQwenConversation(live);
        synchronized (live.qwenLock) {
            live.conversation = conversation;
        }
    }

    private OmniRealtimeConversation buildQwenConversation(LiveVoice live) throws Exception {
        OmniRealtimeParam param = OmniRealtimeParam.builder()
                .model(OmeVisionRecognitionService.MODEL)
                .apikey(apiKey)
                .url(qwenUrl)
                .build();
        OmniRealtimeConversation conversation = new OmniRealtimeConversation(param, new VoiceCallback(live));
        try {
            conversation.connect();

            Map<String, Object> extra = new HashMap<>();
            extra.put("instructions", VOICE_SYSTEM_INSTRUCTIONS);
            extra.put("tools", buildVoiceTools());
            extra.put("temperature", 0.1);
            extra.put("smooth_output", false);
            conversation.updateSession(OmniRealtimeConfig.builder()
                    .modalities(Arrays.asList(OmniRealtimeModality.AUDIO, OmniRealtimeModality.TEXT))
                    .voice("Tina")
                    .inputAudioFormat(OmniRealtimeAudioFormat.PCM_16000HZ_MONO_16BIT)
                    .outputAudioFormat(OmniRealtimeAudioFormat.PCM_24000HZ_MONO_16BIT)
                    .enableTurnDetection(false)
                    .enableInputAudioTranscription(true)
                    .parameters(extra)
                    .build());
            return conversation;
        } catch (Exception ex) {
            try { conversation.close(); } catch (Exception ignored) {}
            throw ex;
        }
    }

    /**
     * Start each new observation with a clean model context.  Otherwise the model
     * remembers previously handled items/frames from the same door-open session
     * and starts answering "没看到物品" instead of calling record_food_event.
     * Called after a candidate is resolved/committed; the device cooldown hides
     * most of the reconnect latency.
     */
    private void resetQwenConversation(LiveVoice live) {
        synchronized (live.qwenLock) {
            if (live.ended || live.ending) return;
            OmniRealtimeConversation old = live.conversation;
            try {
                OmniRealtimeConversation fresh = buildQwenConversation(live);
                if (live.ended || live.ending) {
                    try { fresh.close(); } catch (Exception ignored) {}
                    return;
                }
                live.conversation = fresh;
                if (old != null) {
                    try { old.close(); } catch (Exception ex) {
                        log.debug("close old Qwen failed", ex);
                    }
                }
                log.info("[voice.qwen][session {}] conversation reset",
                        live.session.getSessionNo());
            } catch (Exception ex) {
                // Keep the previous conversation usable if the reconnect failed.
                log.warn("[voice.qwen][session {}] reset failed: {}",
                        live.session.getSessionNo(), rootMessage(ex));
            }
        }
    }

    private void closeQwen(LiveVoice live) {
        synchronized (live.qwenLock) {
            OmniRealtimeConversation conversation = live.conversation;
            live.conversation = null;
            if (conversation != null) {
                try {
                    conversation.close();
                } catch (Exception ex) {
                    log.debug("close Qwen failed", ex);
                }
            }
        }
    }

    private class VoiceCallback extends OmniRealtimeCallback {
        private final LiveVoice live;

        VoiceCallback(LiveVoice live) {
            this.live = live;
        }

        @Override
        public void onOpen() {}

        @Override
        public void onError(Throwable t) {
            ActiveTurn at = live.activeTurn;
            if (at != null) at.future.completeExceptionally(t);
            log.warn("[voice.qwen][session {}] error", live.session.getId(), t);
        }

        @Override
        public void onClose(int code, String reason) {
            ActiveTurn at = live.activeTurn;
            if (at != null) {
                at.future.completeExceptionally(new IllegalStateException("Qwen connection closed: " + code + " " + reason));
            }
        }

        @Override
        public void onEvent(JsonObject message) {
            String type = message.has("type") ? message.get("type").getAsString() : "";
            ActiveTurn at = live.activeTurn;
            if ("response.audio.delta".equals(type)) {
                if (at != null && message.has("delta")) {
                    try {
                        sendBinary(live, Base64.getDecoder().decode(message.get("delta").getAsString()));
                    } catch (Exception ex) {
                        log.warn("[voice.qwen] invalid audio delta", ex);
                    }
                }
                return;
            }
            if ("response.audio_transcript.delta".equals(type) || "response.text.delta".equals(type)) {
                if (at != null && message.has("delta")) {
                    at.text.append(message.get("delta").getAsString());
                    sendJson(live, obj("type", "text_delta", "text", message.get("delta").getAsString()));
                }
                return;
            }
            if ("response.function_call_arguments.done".equals(type)) {
                if (at != null) at.calls.add(message);
                return;
            }
            if ("response.done".equals(type)) {
                if (at != null) {
                    live.activeTurn = null;
                    at.future.complete(at);
                }
                return;
            }
            if ("error".equals(type)) {
                if (at != null) at.future.completeExceptionally(new IllegalStateException(message.toString()));
            }
        }
    }

    private ActiveTurn awaitTurn(LiveVoice live, String instruction, List<OmniRealtimeModality> modalities,
                                 long timeoutSeconds) throws Exception {
        ActiveTurn at = new ActiveTurn();
        if (live.activeTurn != null) {
            throw new IllegalStateException("another Qwen response is still in progress");
        }
        live.activeTurn = at;
        try {
            live.conversation.createResponse(instruction, modalities);
            try {
                at.future.get(timeoutSeconds, TimeUnit.SECONDS);
                return at;
            } catch (TimeoutException ex) {
                try { live.conversation.cancelResponse(); } catch (Exception ignored) {}
                throw new IllegalStateException("Qwen response timeout after " + timeoutSeconds + "s");
            } catch (ExecutionException ex) {
                throw new IllegalStateException("Qwen response failed: " + rootMessage(ex), ex.getCause());
            }
        } finally {
            if (live.activeTurn == at) live.activeTurn = null;
        }
    }

    private JsonObject findCall(ActiveTurn turn, String name) {
        JsonObject found = null;
        for (JsonObject call : turn.calls) {
            if (call.has("name") && name.equals(call.get("name").getAsString())) found = call;
        }
        return found;
    }

    private JsonObject parseArgs(JsonObject call) {
        JsonElement args = call.get("arguments");
        if (args == null || args.isJsonNull()) return new JsonObject();
        if (args.isJsonObject()) return args.getAsJsonObject();
        String raw = args.getAsString();
        return JsonParser.parseString(raw).getAsJsonObject();
    }

    private void sendFunctionOutput(LiveVoice live, JsonObject call, Object output) {
        JsonObject item = new JsonObject();
        item.addProperty("id", "item_" + UUID.randomUUID().toString().replace("-", ""));
        item.addProperty("type", "function_call_output");
        item.addProperty("call_id", call.get("call_id").getAsString());
        item.addProperty("output", output instanceof String ? (String) output : gson.toJson(output));
        live.conversation.createItem(item);
    }

    private void sendCandidate(LiveVoice live, Candidate c) {
        JsonObject m = obj("type", "candidate", "candidateId", c.id, "status", c.state,
                "action", str(c.result.get("action")), "name", str(c.result.get("name")));
        Object count = c.result.get("count");
        if (count instanceof Number) m.addProperty("count", (Number) count);
        m.addProperty("unit", str(c.result.get("unit")));
        m.addProperty("confidence", "committed".equals(c.state) ? omeProperties.getConfidence().getHigh() : 0);
        m.addProperty("nameSource", str(c.result.get("name_source")));
        m.addProperty("appearance", str(c.result.get("appearance")));
        sendJson(live, m);
    }

    private void sendError(LiveVoice live, String message) {
        try {
            sendJson(live, obj("type", "error", "message", message));
        } catch (Exception ignored) {}
    }

    /** Soft observation outcome: ask the device to recapture while the door stays open. */
    private void sendObserveRetry(LiveVoice live, String reason, String message) {
        try {
            sendJson(live, obj("type", "observe_retry", "reason", reason,
                    "message", message == null ? "" : message));
        } catch (Exception ignored) {}
    }

    /** Build the per-observe Qwen instruction for a known or uncertain direction. */
    private String buildObserveTrigger(String hint, boolean directionUncertain) {
        return directionUncertain
                ? OmeVisionRecognitionService.UNKNOWN_DIRECTION_INSTRUCTION
                    + "\n" + OmeVisionRecognitionService.TRIGGER_INSTRUCTION_DIRECTION_UNKNOWN
                : OmeVisionRecognitionService.ACTION_HINT_INSTRUCTIONS.get(hint)
                    + "\n" + OmeVisionRecognitionService.TRIGGER_INSTRUCTION_SINGLE;
    }

    private void sendJson(LiveVoice live, JsonObject message) {
        synchronized (live.socket) {
            try {
                if (live.socket.isOpen()) {
                    live.socket.sendMessage(new TextMessage(gson.toJson(message)));
                }
            } catch (Exception ex) {
                log.debug("send ws failed", ex);
            }
        }
    }

    private void sendBinary(LiveVoice live, byte[] data) {
        if (data == null || data.length == 0) return;
        synchronized (live.socket) {
            try {
                if (live.socket.isOpen()) live.socket.sendMessage(new BinaryMessage(data));
            } catch (Exception ex) {
                log.debug("send ws binary failed", ex);
            }
        }
    }

    private void sendSpeakStart(LiveVoice live, String kind, long candidateId) {
        sendJson(live, obj("type", "speak_start", "kind", kind, "candidateId", candidateId));
    }

    private void sendSpeakDone(LiveVoice live, String kind, long candidateId) {
        sendJson(live, obj("type", "speak_done", "kind", kind, "candidateId", candidateId));
    }

    private static void closeQuietly(WebSocketSession socket, CloseStatus status) {
        try { if (socket != null && socket.isOpen()) socket.close(status); } catch (Exception ignored) {}
    }

    private static JsonObject obj(Object... kv) {
        JsonObject o = new JsonObject();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            String k = String.valueOf(kv[i]);
            Object v = kv[i + 1];
            if (v == null) {
                o.add(k, com.google.gson.JsonNull.INSTANCE);
            } else if (v instanceof JsonElement) {
                o.add(k, (JsonElement) v);
            } else if (v instanceof Number) {
                o.addProperty(k, (Number) v);
            } else if (v instanceof Boolean) {
                o.addProperty(k, (Boolean) v);
            } else {
                o.addProperty(k, String.valueOf(v));
            }
        }
        return o;
    }

    private static JsonObject obj(JsonElement extra, Object... kv) {
        JsonObject o = obj(kv);
        o.add("data", extra);
        return o;
    }

    private String makeQuestion(Map<String, Object> r) {
        String action = str(r.get("action"));
        String verb = "put_in".equals(action) ? "放进" : "拿出";
        String lead = Boolean.TRUE.equals(r.get("direction_uncertain"))
                ? "你刚是放进冰箱还是拿出冰箱的" : "你刚" + verb + "冰箱的";
        String name = str(r.get("name"));
        String unit = str(r.get("unit"));
        if (unit.isBlank()) unit = "份";
        String appearance = str(r.get("appearance")).trim();
        if (Boolean.TRUE.equals(r.get("packaging_only"))) {
            return lead + "那个" + OmeVisionRecognitionService.packagingLabel(appearance)
                    + "里装的是什么？有几个？";
        }
        if (!name.isBlank()) {
            Integer count = toInt(r.get("count"));
            if (count != null && count > 0) {
                return lead + name + "，数量是 " + count + " " + unit + "，对吗？";
            }
            return lead + name + "，有几" + unit + "？";
        }
        if (!appearance.isBlank()) {
            return lead + "那个" + appearance + "是什么？有几个？";
        }
        return lead + "那个东西是什么？有几个？";
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }

    private static String abbreviate(String s, int max) {
        if (s == null) return "";
        String x = s.replace('\n', ' ').trim();
        return x.length() <= max ? x : x.substring(0, max) + "...";
    }

    private static String firstArg(JsonObject args, String... keys) {
        if (args == null) return "";
        for (String k : keys) {
            if (args.has(k) && !args.get(k).isJsonNull()) {
                String v = str(args.get(k)).trim();
                if (!v.isEmpty()) return v;
            }
        }
        return "";
    }

    private static String normalizeActionValue(String raw) {
        if (raw == null) return null;
        String x = raw.trim().toLowerCase(java.util.Locale.ROOT);
        while (x.length() >= 2 && ((x.startsWith("\"") && x.endsWith("\""))
                || (x.startsWith("'") && x.endsWith("'")))) {
            x = x.substring(1, x.length() - 1).trim();
        }
        if (x.isEmpty()) return null;
        if (x.contains("不是") || x.contains("不要") || x.contains("别")) return null;
        if (x.equals("put_in") || x.equals("put in") || x.equals("putin")
                || x.equals("放进") || x.equals("放入") || x.equals("放进去")
                || x.equals("放进冰箱") || x.equals("放入冰箱")
                || x.equals("放进冰箱的") || x.equals("放进来的")) return "put_in";
        if (x.equals("take_out") || x.equals("take out") || x.equals("takeout")
                || x.equals("拿出") || x.equals("取出") || x.equals("拿出来")
                || x.equals("拿出冰箱") || x.equals("取出来")
                || x.equals("拿出冰箱的") || x.equals("拿出来的")) return "take_out";
        return null;
    }

    private static String cleanUserValue(String s) {
        if (s == null) return "";
        String x = s.trim();
        while (x.length() >= 2) {
            char a = x.charAt(0), b = x.charAt(x.length() - 1);
            boolean pair = (a == '"' && b == '"') || (a == '\'' && b == '\'')
                    || (a == '“' && b == '”') || (a == '「' && b == '」');
            if (!pair) break;
            x = x.substring(1, x.length() - 1).trim();
        }
        return x;
    }

    private static Integer toInt(Object o) {
        if (o == null) return null;
        try { return Integer.valueOf(String.valueOf(o)); } catch (Exception e) { return null; }
    }

    private static String rootMessage(Throwable t) {
        Throwable x = t;
        while (x.getCause() != null) x = x.getCause();
        return x.getMessage() == null ? x.getClass().getSimpleName() : x.getMessage();
    }

    private static List<Map<String, Object>> buildVoiceTools() {
        List<Map<String, Object>> tools = new ArrayList<>(OmeVisionRecognitionService.buildTools());
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("clarification_id", prop("integer", null, null));
        props.put("confirmed", prop("boolean", null, null));
        props.put("corrected_name", prop("string", "用户纠正后的名称；没有纠正可不填", null));
        props.put("corrected_count", prop("integer", "用户纠正后的数量；没有纠正可不填", null));
        props.put("corrected_unit", prop("string", null, null));
        props.put("corrected_action", prop("string",
                "用户明确说放进填 put_in；明确说拿出填 take_out；必须用英文枚举值，不要说中文；没说方向不要填",
                List.of("put_in", "take_out")));
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("type", "object");
        params.put("properties", props);
        params.put("required", List.of("clarification_id", "confirmed"));
        Map<String, Object> fn = new LinkedHashMap<>();
        fn.put("name", "resolve_food_clarification");
        fn.put("description", "用户回答了上一条确认问题后调用。confirmed=true 表示确认或用户给出了正确名称/数量；confirmed=false 表示用户否认或不知道。");
        fn.put("parameters", params);
        Map<String, Object> tool = new LinkedHashMap<>();
        tool.put("type", "function");
        tool.put("function", fn);
        tools.add(tool);
        return tools;
    }

    private static Map<String, Object> prop(String type, String description, List<String> enums) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("type", type);
        if (description != null) p.put("description", description);
        if (enums != null) p.put("enum", enums);
        return p;
    }

    // ------------------------------------------------------------------
    // In-memory state
    // ------------------------------------------------------------------

    public static class LiveVoice {
        public final OmeDeviceDO device;
        public final OmeFridgeSessionDO session;
        public final WebSocketSession socket;
        public final Object lock = new Object();
        public final AtomicLong nextCandidateId = new AtomicLong(1);
        public final List<Candidate> candidates = new ArrayList<>();
        public final Object qwenLock = new Object();
        public volatile OmniRealtimeConversation conversation;
        public volatile ActiveTurn activeTurn;
        public volatile Candidate awaiting;
        public volatile boolean receivedAudio;
        public volatile boolean helloDone;
        public volatile boolean ended;
        /** end() 正在写库，防止并发重复落库；与 ended 分开，失败时允许重试 */
        public volatile boolean ending;
        /** 最近一次收到客户端消息（text/binary，含 ping）的时间 */
        public volatile long lastActivityAt = System.currentTimeMillis();

        LiveVoice(OmeDeviceDO device, OmeFridgeSessionDO session, WebSocketSession socket) {
            this.device = device;
            this.session = session;
            this.socket = socket;
        }

        public void touch() {
            this.lastActivityAt = System.currentTimeMillis();
        }
    }

    public static class Candidate {
        public final long id;
        public final Map<String, Object> result;
        public final String actionHint;
        public final List<Long> frameAssetIds = new CopyOnWriteArrayList<>();
        public volatile CompletableFuture<List<Long>> frameFuture;
        public String question;
        public String state; // committed / awaiting_confirmation / confirmed / cancelled

        Candidate(long id, Map<String, Object> result, String actionHint) {
            this.id = id;
            this.result = new LinkedHashMap<>(result);
            this.actionHint = actionHint;
        }
    }

    public static class ActiveTurn {
        public final CompletableFuture<ActiveTurn> future = new CompletableFuture<>();
        public final List<JsonObject> calls = new CopyOnWriteArrayList<>();
        public final StringBuilder text = new StringBuilder();
    }
}
