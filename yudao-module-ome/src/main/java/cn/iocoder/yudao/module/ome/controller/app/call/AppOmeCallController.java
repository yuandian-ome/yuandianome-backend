package cn.iocoder.yudao.module.ome.controller.app.call;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ome.framework.config.OmeProperties;
import cn.iocoder.yudao.module.ome.service.call.OmeCallService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.annotation.security.PermitAll;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.DEVICE_INGEST_UNAUTHORIZED;

/**
 * 畅连通话：手机端 API + 设备端长轮询接口。
 *
 * 手机端（需登录）：
 *   POST /ome/call/start            发起通话
 *   GET  /ome/call/status           查询状态（同时作为手机端心跳）
 *   GET  /ome/call/frame            获取设备最新一帧画面（JPEG）
 *   POST /ome/call/audio            上传麦克风 PCM 分片（16 kHz 单声道 S16_LE）
 *   POST /ome/call/end              挂断
 *
 * 设备端（X-Ome-Device-Secret 校验，@PermitAll）：
 *   GET  /ome/call/device/incoming       长轮询待接听来电
 *   POST /ome/call/device/accept         接听
 *   POST /ome/call/device/frame          上传 JPEG 帧
 *   GET  /ome/call/device/audio/next     长轮询拉取待播放语音分片
 *   GET  /ome/call/device/state          查询通话状态
 *   POST /ome/call/device/end            设备端结束通话
 */
@Tag(name = "用户 App - 畅连通话")
@RestController
@RequestMapping("/ome/call")
@Validated
@Slf4j
public class AppOmeCallController {

    @Resource
    private OmeCallService callService;
    @Resource
    private OmeProperties omeProperties;

    // ------------------------------------------------------------------
    // 手机端
    // ------------------------------------------------------------------

    @PostMapping("/start")
    @Operation(summary = "发起与设备的畅连通话")
    public CommonResult<Map<String, Object>> start(@RequestBody Map<String, Object> body) {
        try {
            Long deviceId = parseLong(body == null ? null : body.get("deviceId"));
            if (deviceId == null) {
                return CommonResult.error(400, "deviceId required");
            }
            return success(callService.startCall(getLoginUserId(), deviceId));
        } catch (Exception ex) {
            return CommonResult.error(400, friendly(ex));
        }
    }

    @GetMapping("/status")
    @Operation(summary = "查询通话状态")
    public CommonResult<Map<String, Object>> status(@RequestParam("callId") String callId) {
        try {
            return success(callService.getStatus(getLoginUserId(), callId));
        } catch (Exception ex) {
            return CommonResult.error(400, friendly(ex));
        }
    }

    @GetMapping("/frame")
    @Operation(summary = "获取设备当前实时画面（JPEG，支持 sinceSeq/waitMs 长轮询）")
    public ResponseEntity<byte[]> frame(
            @RequestParam("callId") String callId,
            @RequestParam(value = "sinceSeq", required = false) Long sinceSeq,
            @RequestParam(value = "waitMs", required = false, defaultValue = "0") Long waitMs) {
        try {
            OmeCallService.FrameResult result = callService.getFrame(getLoginUserId(), callId, sinceSeq, waitMs);
            HttpHeaders headers = new HttpHeaders();
            headers.setCacheControl("no-store, no-cache, must-revalidate");
            headers.setPragma("no-cache");
            headers.set("X-Ome-Call-Status", StrUtil.blankToDefault(result.getStatus(), "unknown"));
            headers.set("X-Ome-Frame-Seq", String.valueOf(result.getFrameSeq()));
            if (StrUtil.isNotBlank(result.getError())) {
                headers.set("X-Ome-Call-Error", URLEncoder.encode(result.getError(), StandardCharsets.UTF_8));
            }
            byte[] frame = result.getFrame();
            if (frame == null || frame.length == 0) {
                return ResponseEntity.noContent().headers(headers).build();
            }
            headers.setContentType(MediaType.IMAGE_JPEG);
            return ResponseEntity.ok().headers(headers).body(frame);
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
    }

    @PostMapping("/audio")
    @Operation(summary = "上传手机端麦克风 PCM 分片，转发到设备喇叭播放")
    public CommonResult<Boolean> audio(@RequestParam("callId") String callId,
                                       @RequestBody byte[] audio) {
        try {
            callService.pushPhoneAudio(getLoginUserId(), callId, audio);
            return success(true);
        } catch (Exception ex) {
            return CommonResult.error(400, friendly(ex));
        }
    }

    @PostMapping("/end")
    @Operation(summary = "挂断通话")
    public CommonResult<Map<String, Object>> end(@RequestParam("callId") String callId) {
        try {
            return success(callService.endCall(getLoginUserId(), callId));
        } catch (Exception ex) {
            return CommonResult.error(400, friendly(ex));
        }
    }

    // ------------------------------------------------------------------
    // 设备端（X-Ome-Device-Secret）
    // ------------------------------------------------------------------

    @GetMapping("/device/incoming")
    @PermitAll
    @Operation(summary = "设备端长轮询等待来电")
    public CommonResult<Map<String, Object>> incoming(
            @RequestHeader(value = "X-Ome-Device-Secret", required = false) String secret,
            @RequestParam("deviceSn") String deviceSn,
            @RequestParam(value = "timeout", required = false, defaultValue = "20000") Long timeout) {
        checkSecret(secret);
        try {
            Map<String, Object> data = callService.waitIncomingCall(deviceSn,
                    timeout == null ? 20_000L : timeout);
            return success(data);
        } catch (Exception ex) {
            return CommonResult.error(400, friendly(ex));
        }
    }

    @PostMapping("/device/accept")
    @PermitAll
    @Operation(summary = "设备端接听来电")
    public CommonResult<Map<String, Object>> accept(
            @RequestHeader(value = "X-Ome-Device-Secret", required = false) String secret,
            @RequestBody Map<String, Object> body) {
        checkSecret(secret);
        try {
            String deviceSn = str(body == null ? null : body.get("deviceSn"));
            String callId = str(body == null ? null : body.get("callId"));
            return success(callService.acceptCall(deviceSn, callId));
        } catch (Exception ex) {
            return CommonResult.error(400, friendly(ex));
        }
    }

    @PostMapping("/device/frame")
    @PermitAll
    @Operation(summary = "设备端上传实时画面帧")
    public CommonResult<Boolean> deviceFrame(
            @RequestHeader(value = "X-Ome-Device-Secret", required = false) String secret,
            @RequestParam("deviceSn") String deviceSn,
            @RequestParam("callId") String callId,
            @RequestBody byte[] frame) {
        checkSecret(secret);
        try {
            callService.pushFrame(deviceSn, callId, frame);
            return success(true);
        } catch (Exception ex) {
            return CommonResult.error(400, friendly(ex));
        }
    }

    @GetMapping("/device/audio/next")
    @PermitAll
    @Operation(summary = "设备端拉取待播放的语音分片")
    public ResponseEntity<byte[]> deviceAudioNext(
            @RequestHeader(value = "X-Ome-Device-Secret", required = false) String secret,
            @RequestParam("deviceSn") String deviceSn,
            @RequestParam("callId") String callId,
            @RequestParam(value = "timeout", required = false, defaultValue = "2000") Long timeout) {
        checkSecret(secret);
        try {
            OmeCallService.AudioPull pull = callService.pullAudio(deviceSn, callId,
                    timeout == null ? 2_000L : timeout);
            HttpHeaders headers = new HttpHeaders();
            headers.set("X-Ome-Call-Status", StrUtil.blankToDefault(pull.getStatus(), "unknown"));
            headers.setCacheControl("no-store");
            if (StrUtil.isNotBlank(pull.getError())) {
                headers.set("X-Ome-Call-Error", URLEncoder.encode(pull.getError(), StandardCharsets.UTF_8));
            }
            byte[] data = pull.getData();
            if (data == null || data.length == 0) {
                return ResponseEntity.status(HttpStatus.NO_CONTENT).headers(headers).build();
            }
            headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
            return ResponseEntity.ok().headers(headers).body(data);
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
    }

    @GetMapping("/device/state")
    @PermitAll
    @Operation(summary = "设备端查询通话状态")
    public CommonResult<Map<String, Object>> deviceState(
            @RequestHeader(value = "X-Ome-Device-Secret", required = false) String secret,
            @RequestParam("deviceSn") String deviceSn,
            @RequestParam("callId") String callId) {
        checkSecret(secret);
        try {
            return success(callService.getDeviceCallState(deviceSn, callId));
        } catch (Exception ex) {
            return CommonResult.error(400, friendly(ex));
        }
    }

    @PostMapping("/device/end")
    @PermitAll
    @Operation(summary = "设备端结束通话")
    public CommonResult<Map<String, Object>> deviceEnd(
            @RequestHeader(value = "X-Ome-Device-Secret", required = false) String secret,
            @RequestBody Map<String, Object> body) {
        checkSecret(secret);
        try {
            String deviceSn = str(body == null ? null : body.get("deviceSn"));
            String callId = str(body == null ? null : body.get("callId"));
            String reason = str(body == null ? null : body.get("reason"));
            String message = str(body == null ? null : body.get("message"));
            return success(callService.deviceEndCall(deviceSn, callId, reason, message));
        } catch (Exception ex) {
            return CommonResult.error(400, friendly(ex));
        }
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private void checkSecret(String secret) {
        if (secret == null || !secret.equals(omeProperties.getDevice().getIngestSecret())) {
            throw exception(DEVICE_INGEST_UNAUTHORIZED);
        }
    }

    private static String friendly(Exception ex) {
        String msg = ex.getMessage();
        if (msg == null || msg.isBlank()) {
            return "操作失败，请稍后重试";
        }
        return msg;
    }

    private static Long parseLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        try {
            return Long.valueOf(String.valueOf(value).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }
}
