package cn.iocoder.yudao.module.ome.controller.app.voice;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ome.controller.app.voice.vo.AppOmeVoiceTextReqVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.voice.OmeVoiceInteractionDO;
import cn.iocoder.yudao.module.ome.service.voice.OmeVoiceAsrService;
import cn.iocoder.yudao.module.ome.service.voice.OmeVoiceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.error;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;

@Slf4j
@Tag(name = "用户 App - 语音")
@RestController
@RequestMapping("/ome/voice")
@Validated
public class AppOmeVoiceController {

    private static final long MAX_AUDIO_FILE_BYTES = 4 * 1024 * 1024L;

    @Resource
    private OmeVoiceService voiceService;
    @Resource
    private OmeVoiceAsrService voiceAsrService;

    @PostMapping("/text")
    @Operation(summary = "语音文本入口")
    public CommonResult<OmeVoiceInteractionDO> text(@Valid @RequestBody AppOmeVoiceTextReqVO reqVO) {
        return success(voiceService.handleText(getLoginUserId(), reqVO));
    }

    @PostMapping("/audio")
    @Operation(summary = "语音提问入口：上传录音转写后按文本问答处理")
    public CommonResult<OmeVoiceInteractionDO> audio(
            @RequestPart("file") MultipartFile file,
            @RequestParam(value = "homeId", required = false) Long homeId,
            @RequestParam(value = "deviceId", required = false) Long deviceId) {
        if (file == null || file.isEmpty()) {
            return error(400, "没有收到语音数据");
        }
        if (file.getSize() > MAX_AUDIO_FILE_BYTES) {
            return error(400, "语音过长，请控制在 60 秒以内");
        }
        try {
            String text = voiceAsrService.transcribe(file.getBytes());
            AppOmeVoiceTextReqVO reqVO = new AppOmeVoiceTextReqVO();
            reqVO.setHomeId(homeId);
            reqVO.setDeviceId(deviceId);
            reqVO.setText(text);
            return success(voiceService.handleText(getLoginUserId(), reqVO));
        } catch (IllegalArgumentException ex) {
            return error(400, ex.getMessage());
        } catch (IllegalStateException ex) {
            log.warn("[app.voice.audio] transcribe failed: {}", ex.getMessage());
            return error(500, ex.getMessage());
        } catch (Exception ex) {
            log.warn("[app.voice.audio] transcribe failed", ex);
            return error(500, "语音识别失败，请改用文字提问");
        }
    }

    @GetMapping("/interactions")
    @Operation(summary = "我的对话记录（含设备语音与小程序对话）")
    public CommonResult<List<OmeVoiceInteractionDO>> interactions(
            @RequestParam(value = "limit", required = false) Integer limit,
            @RequestParam(value = "homeId", required = false) Long homeId) {
        return success(voiceService.listInteractions(getLoginUserId(), homeId, limit));
    }
}
