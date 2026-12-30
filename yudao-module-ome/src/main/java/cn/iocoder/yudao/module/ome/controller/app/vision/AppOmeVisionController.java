package cn.iocoder.yudao.module.ome.controller.app.vision;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.ome.controller.app.clarify.vo.AppOmeClarificationAnswerReqVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.clarify.OmeClarificationDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.inventory.OmeInventoryBeliefDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.observation.OmeObservationDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.session.OmeFridgeSessionDO;
import cn.iocoder.yudao.module.ome.dal.mysql.clarify.OmeClarificationMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.observation.OmeObservationMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.session.OmeFridgeSessionMapper;
import cn.iocoder.yudao.module.ome.enums.OmeSessionStatusEnum;
import cn.iocoder.yudao.module.ome.framework.config.OmeProperties;
import cn.iocoder.yudao.module.ome.service.clarify.OmeClarificationService;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceAuthService;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceSettingService;
import cn.iocoder.yudao.module.ome.service.inventory.OmeInventoryBeliefService;
import cn.iocoder.yudao.module.ome.service.vision.OmeVisionRecognitionService;
import cn.iocoder.yudao.module.ome.service.vision.OmeVisionVoiceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import jakarta.validation.Valid;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;

/**
 * Device-facing Qwen vision session API.
 *
 * start -> only creates a CAPTURING session.
 * end   -> closes the session, invokes Qwen once, and ONLY THEN writes the
 *          existing Ome observation -> inventory belief -> clarification rows.
 */
@Tag(name = "用户 App - 设备视觉会话")
@RestController
@RequestMapping("/ome/vision")
@Validated
@Slf4j
public class AppOmeVisionController {

    private static final String MODEL = "qwen3.8-omni-flash-realtime";
    private static final long VISION_SESSION_STALE_SECONDS = 90L;

    @Resource
    private OmeProperties omeProperties;
    @Resource
    private OmeDeviceMapper deviceMapper;
    @Resource
    private OmeFridgeSessionMapper sessionMapper;
    @Resource
    private OmeObservationMapper observationMapper;
    @Resource
    private OmeClarificationMapper clarificationMapper;
    @Resource
    private OmeVisionRecognitionService visionRecognitionService;
    @Resource
    private OmeVisionVoiceService voiceService;
    @Resource
    private OmeInventoryBeliefService inventoryBeliefService;
    @Resource
    private OmeClarificationService clarificationService;
    @Resource
    private OmeDeviceSettingService deviceSettingService;
    @Resource
    private OmeDeviceAuthService deviceAuthService;

    @PostMapping("/start")
    @PermitAll
    @Operation(summary = "设备视觉会话开始：仅建会话，不写库存")
    public CommonResult<?> start(@RequestHeader(value = "X-Ome-Device-Secret", required = false) String secret,
                                 @RequestBody VisionStartReq req) {
        deviceAuthService.checkDeviceSecretBySn(req == null ? null : req.getDeviceSn(), secret);
        if (req == null || StrUtil.isBlank(req.getDeviceSn())) {
            return CommonResult.error(400, "deviceSn required");
        }
        OmeDeviceDO device = deviceMapper.selectBoundBySn(req.getDeviceSn().trim());
        if (device == null) {
            return CommonResult.error(404, "device not found or not bound");
        }
        // 设备设置「基本功能 -> 开关门时识别食材」关闭后拒绝开启视觉识别会话
        if (!deviceSettingService.isImageConsentEnabled(device.getId())) {
            return CommonResult.error(403, "已关闭开关门时识别食材，无法开始识别");
        }
        String sessionNo;
        String requestId = StrUtil.trim(req.getRequestId());
        if (StrUtil.isNotBlank(requestId)) {
            if (requestId.length() > 64) {
                return CommonResult.error(400, "requestId is too long (max 64)");
            }
            OmeFridgeSessionDO idempotent = sessionMapper.selectByDeviceIdAndRequestId(device.getId(), requestId);
            if (idempotent != null) {
                return success(sessionResult(idempotent, true));
            }
        }
        // Server owns sessionNo. If the device retries without a requestId,
        // reuse the still-open door session instead of opening a second one.
        OmeFridgeSessionDO open = sessionMapper.selectLatestOpenByDeviceId(device.getId());
        if (open != null && OmeSessionStatusEnum.CAPTURING.getStatus().equals(open.getStatus())) {
            boolean stale = open.getOpenedAt() != null
                    && Duration.between(open.getOpenedAt(), LocalDateTime.now()).getSeconds() > VISION_SESSION_STALE_SECONDS;
            if (!stale) {
                return success(sessionResult(open, true));
            }
            OmeFridgeSessionDO timeout = new OmeFridgeSessionDO();
            timeout.setId(open.getId());
            timeout.setStatus(OmeSessionStatusEnum.UPLOAD_TIMEOUT.getStatus());
            timeout.setClosedAt(LocalDateTime.now());
            timeout.setFailReason("vision start timeout after " + VISION_SESSION_STALE_SECONDS + "s");
            sessionMapper.updateById(timeout);
        }
        sessionNo = "vis_" + IdUtil.getSnowflakeNextIdStr();
        OmeFridgeSessionDO session = OmeFridgeSessionDO.builder()
                .sessionNo(sessionNo)
                .requestId(StrUtil.blankToDefault(requestId, null))
                .deviceId(device.getId())
                .homeId(device.getHomeId())
                .zone(StrUtil.blankToDefault(req.getZone(), "cold_front"))
                .status(OmeSessionStatusEnum.CAPTURING.getStatus())
                .openedAt(LocalDateTime.now())
                .build();
        try {
            sessionMapper.insert(session);
        } catch (DuplicateKeyException ex) {
            // Two retries with the same requestId raced; return the winner.
            OmeFridgeSessionDO winner = StrUtil.isBlank(requestId) ? null
                    : sessionMapper.selectByDeviceIdAndRequestId(device.getId(), requestId);
            if (winner != null) {
                return success(sessionResult(winner, true));
            }
            throw ex;
        }
        return success(sessionResult(session, false));
    }

    @PostMapping("/end")
    @PermitAll
    @Operation(summary = "设备视觉会话结束：识别并一次性写入现有业务模型")
    public CommonResult<?> end(@RequestHeader(value = "X-Ome-Device-Secret", required = false) String secret,
                               @RequestBody VisionEndReq req) {
        deviceAuthService.checkDeviceSecretBySn(req == null ? null : req.getDeviceSn(), secret);
        if (req == null || StrUtil.isBlank(req.getDeviceSn()) || StrUtil.isBlank(req.getSessionNo())) {
            return CommonResult.error(400, "deviceSn and sessionNo required");
        }
        OmeDeviceDO device = deviceMapper.selectBoundBySn(req.getDeviceSn().trim());
        if (device == null) {
            return CommonResult.error(404, "device not found or not bound");
        }
        OmeFridgeSessionDO session = sessionMapper.selectBySessionNo(req.getSessionNo().trim());
        if (session == null || !Objects.equals(session.getDeviceId(), device.getId())) {
            return CommonResult.error(404, "vision session not found");
        }
        if (OmeSessionStatusEnum.DONE.getStatus().equals(session.getStatus())) {
            return success(duplicateResult(session));
        }
        // New continuous-session path: end only finalizes candidates gathered
        // over the WebSocket.  Frames in an end request are legacy-only.
        List<String> frames = req.getFrames();
        if (frames == null || frames.isEmpty()) {
            try {
                return success(voiceService.endBySessionNo(session.getSessionNo(), req.getEndReason()));
            } catch (Exception ex) {
                return CommonResult.error(409, ex.getMessage());
            }
        }
        if (frames.size() != 5) {
            return CommonResult.error(400, "frames must contain exactly 5 JPEG base64 strings");
        }

        // The end signal closes the session. Until this point no observation or
        // inventory row has been created.
        OmeFridgeSessionDO processing = new OmeFridgeSessionDO();
        processing.setId(session.getId());
        processing.setStatus(OmeSessionStatusEnum.PROCESSING.getStatus());
        processing.setClosedAt(LocalDateTime.now());
        sessionMapper.updateById(processing);

        Map<String, Object> result;
        try {
            result = visionRecognitionService.recognize(frames, req.getActionHint());
            if (result == null) {
                markFailed(session.getId(), "Qwen vision returned no result");
                return CommonResult.error(502, "Qwen vision returned no result");
            }
        } catch (Exception ex) {
            log.warn("[vision.end][session {}] Qwen call failed", session.getId(), ex);
            markFailed(session.getId(), "视觉识别服务异常: " + ex.getMessage());
            return CommonResult.error(502, "vision service call failed");
        }

        String status = String.valueOf(result.get("status"));
        boolean committed = "committed".equals(status);
        boolean needConfirmation = "need_confirmation".equals(status);
        if (!committed && !needConfirmation) {
            markFailed(session.getId(), "Qwen vision returned " + status + " " + result.get("message"));
            return success(Map.of("status", "failed", "message", String.valueOf(result.get("message")), "sessionId", session.getId()));
        }

        String name = str(result.get("name"));
        // A named but unverified candidate gets high-1 → "刚放进去的是 X，对吗？".
        // An unnamed candidate must fall below mid → "有一件物品没看清，可以告诉我是什么吗？".
        int confidence = committed ? omeProperties.getConfidence().getHigh()
                : (StrUtil.isNotBlank(name) ? Math.max(0, omeProperties.getConfidence().getHigh() - 1)
                : Math.max(0, omeProperties.getConfidence().getMid() - 1));
        String displayName = StrUtil.isBlank(name) ? "待确认物品" : name;
        String rawJson = JsonUtils.toJsonString(result);

        OmeObservationDO observation = OmeObservationDO.builder()
                .sessionId(session.getId())
                .deviceId(device.getId())
                .zone(session.getZone())
                .type("detect")
                .name(displayName)
                .confidence(confidence)
                .rawJson(rawJson)
                .modelVersion(MODEL)
                .build();
        observationMapper.insert(observation);

        OmeInventoryBeliefDO belief = inventoryBeliefService.applyObservation(observation);
        clarificationService.maybeCreateFromObservation(observation, belief);
        OmeClarificationDO pendingQuestion = null;
        if (needConfirmation && belief != null) {
            for (OmeClarificationDO c : clarificationMapper.selectPendingBySessionIds(List.of(session.getId()))) {
                if (Objects.equals(c.getBeliefId(), belief.getId())) {
                    pendingQuestion = c;
                    break;
                }
            }
        }

        OmeFridgeSessionDO done = new OmeFridgeSessionDO();
        done.setId(session.getId());
        done.setStatus(OmeSessionStatusEnum.DONE.getStatus());
        done.setClosedAt(processing.getClosedAt());
        done.setModelVersion(MODEL);
        sessionMapper.updateById(done);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("sessionId", session.getId());
        data.put("sessionNo", session.getSessionNo());
        data.put("observationId", observation.getId());
        data.put("beliefId", belief != null ? belief.getId() : null);
        data.put("status", status);
        data.put("action", result.get("action"));
        data.put("name", name);
        data.put("count", result.get("count"));
        data.put("unit", result.get("unit"));
        data.put("confidence", confidence);
        data.put("nameSource", result.get("name_source"));
        data.put("appearance", result.get("appearance"));
        data.put("verified", result.get("verified"));
        if (pendingQuestion != null) {
            data.put("clarificationId", pendingQuestion.getId());
            data.put("question", pendingQuestion.getQuestion());
        }
        return success(data);
    }

    @PostMapping("/answer")
    @PermitAll
    @Operation(summary = "设备回答澄清问题：更新现有库存信念")
    public CommonResult<?> answer(@RequestHeader(value = "X-Ome-Device-Secret", required = false) String secret,
                                  @RequestBody VisionAnswerReq req) {
        deviceAuthService.checkDeviceSecretBySn(req == null ? null : req.getDeviceSn(), secret);
        if (req == null || StrUtil.isBlank(req.getDeviceSn())
                || req.getClarificationId() == null || StrUtil.isBlank(req.getAnswer())) {
            return CommonResult.error(400, "deviceSn, clarificationId and answer required");
        }
        OmeDeviceDO device = deviceMapper.selectBoundBySn(req.getDeviceSn().trim());
        if (device == null) {
            return CommonResult.error(404, "device not found or not bound");
        }
        OmeClarificationDO clarification = clarificationMapper.selectById(req.getClarificationId());
        if (clarification == null || !"pending".equals(clarification.getStatus())) {
            return CommonResult.error(404, "clarification not found or already answered");
        }
        OmeFridgeSessionDO session = sessionMapper.selectById(clarification.getSessionId());
        if (session == null || !Objects.equals(session.getDeviceId(), device.getId())) {
            return CommonResult.error(404, "clarification does not belong to this device");
        }
        if (StrUtil.isNotBlank(req.getSessionNo()) && !Objects.equals(req.getSessionNo(), session.getSessionNo())) {
            return CommonResult.error(404, "clarification does not belong to this session");
        }
        if (device.getUserId() == null) {
            return CommonResult.error(409, "device has no owner user for clarification answer");
        }
        AppOmeClarificationAnswerReqVO vo = new AppOmeClarificationAnswerReqVO();
        vo.setAnswer(req.getAnswer().trim());
        vo.setChannel(StrUtil.blankToDefault(req.getChannel(), "voice"));
        clarificationService.answer(device.getUserId(), clarification.getId(), vo);

        OmeClarificationDO updated = clarificationMapper.selectById(clarification.getId());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("clarificationId", clarification.getId());
        data.put("status", updated.getStatus());
        data.put("sessionId", session.getId());
        data.put("answer", req.getAnswer());
        return success(data);
    }

    private Map<String, Object> sessionResult(OmeFridgeSessionDO s, boolean replayed) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("sessionNo", s.getSessionNo());
        data.put("status", s.getStatus());
        data.put("replayed", replayed);
        if (s.getOpenedAt() != null) {
            data.put("expiresAt", s.getOpenedAt().plusSeconds(VISION_SESSION_STALE_SECONDS).toString());
        }
        return data;
    }

    private Map<String, Object> duplicateResult(OmeFridgeSessionDO s) {
        List<OmeObservationDO> observations = observationMapper.selectListBySessionId(s.getId());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("sessionNo", s.getSessionNo());
        data.put("status", "duplicate");
        data.put("duplicate", true);
        if (!observations.isEmpty()) {
            OmeObservationDO o = observations.get(observations.size() - 1);
            data.put("observationId", o.getId());
            data.put("name", o.getName());
            data.put("confidence", o.getConfidence());
        }
        return data;
    }

    private void markFailed(Long sessionId, String reason) {
        OmeFridgeSessionDO update = new OmeFridgeSessionDO();
        update.setId(sessionId);
        update.setStatus(OmeSessionStatusEnum.FAILED.getStatus());
        update.setFailReason(StrUtil.maxLength(reason, 480));
        sessionMapper.updateById(update);
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    @Data
    public static class VisionStartReq {
        private String deviceSn;
        private String zone;
        private String requestId;
    }

    @Data
    public static class VisionEndReq {
        private String deviceSn;
        private String sessionNo;
        private List<String> frames;
        private String actionHint;
        private String endReason;
    }

    @Data
    public static class VisionAnswerReq {
        private String deviceSn;
        private String sessionNo;
        private Long clarificationId;
        private String answer;
        private String channel;
    }
}
