package cn.iocoder.yudao.module.ome.controller.app.vision;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ome.service.vision.OmePhoneVisionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.constraints.NotNull;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;

/**
 * 用户 App 手机端视频识别：拍摄短视频上传，服务端抽帧后由 Qwen 识别食材。
 */
@Tag(name = "用户 App - 手机视频识别")
@RestController
@RequestMapping("/ome/phone-vision")
@Validated
@Slf4j
public class AppOmePhoneVisionController {

    private static final long MAX_VIDEO_BYTES = 48L * 1024 * 1024;

    @Resource
    private OmePhoneVisionService phoneVisionService;

    @PostMapping("/recognize")
    @Operation(summary = "上传手机拍摄的视频并识别食材")
    public CommonResult<Map<String, Object>> recognize(
            @RequestPart("file") @NotNull(message = "视频文件不能为空") MultipartFile file,
            @RequestParam(value = "homeId", required = false) Long homeId) {
        if (file == null || file.isEmpty()) {
            return CommonResult.error(400, "没有收到视频文件");
        }
        if (file.getSize() > MAX_VIDEO_BYTES) {
            return CommonResult.error(400, "视频文件过大，请控制在 10 秒内");
        }
        Long userId = getLoginUserId();
        try {
            return success(phoneVisionService.recognize(userId, file.getBytes(), homeId));
        } catch (IllegalArgumentException ex) {
            return CommonResult.error(400, ex.getMessage());
        } catch (IllegalStateException ex) {
            log.warn("[phoneVision][user {}] recognize failed: {}", userId, ex.getMessage());
            return CommonResult.error(500, ex.getMessage());
        } catch (Exception ex) {
            log.error("[phoneVision][user {}] recognize error", userId, ex);
            return CommonResult.error(500, "视频识别失败，请稍后重试");
        }
    }
}
