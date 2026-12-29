package cn.iocoder.yudao.module.ome.controller.app.device.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Schema(description = "用户 App - 设备功能设置")
@Data
public class AppOmeDeviceSettingSaveReqVO {

    @NotNull(message = "设备编号不能为空")
    private Long deviceId;

    private String broadcast;
    @Schema(description = "喇叭音量，0-100")
    @Min(value = 0, message = "喇叭音量不能小于 0")
    @Max(value = 100, message = "喇叭音量不能大于 100")
    private Integer speakerVolume;
    private Boolean nightMute;
    private Boolean alertDoor;
    private Boolean alertPower;
    private Boolean imageConsent;
    private Boolean voiceConsent;
    private Boolean roommateAck;
}
