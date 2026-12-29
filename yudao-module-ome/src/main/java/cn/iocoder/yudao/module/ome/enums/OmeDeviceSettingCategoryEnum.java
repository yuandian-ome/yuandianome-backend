package cn.iocoder.yudao.module.ome.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Map;

/**
 * 设备功能设置分类，与小程序「设备设置」页的分组保持一致：
 * 基本功能（feature，设备基础功能）、播报（broadcast）、提醒（alert）、隐私与授权（consent）。
 */
@Getter
@AllArgsConstructor
public enum OmeDeviceSettingCategoryEnum {

    FEATURE("feature", "基本功能"),
    BROADCAST("broadcast", "播报"),
    ALERT("alert", "提醒"),
    CONSENT("consent", "隐私与授权");

    private final String key;
    private final String name;

    private static final Map<String, OmeDeviceSettingCategoryEnum> FIELD_CATEGORY = Map.ofEntries(
            Map.entry("broadcast", BROADCAST),
            Map.entry("speakerVolume", BROADCAST),
            Map.entry("nightMute", BROADCAST),
            Map.entry("alertDoor", ALERT),
            Map.entry("alertPower", ALERT),
            // 开关门时识别食材是设备基础功能，不归入隐私授权
            Map.entry("imageConsent", FEATURE),
            Map.entry("voiceConsent", CONSENT),
            Map.entry("roommateAck", CONSENT)
    );

    /**
     * 根据设置字段名返回所属分类，未知字段返回 null。
     */
    public static OmeDeviceSettingCategoryEnum ofField(String field) {
        return field == null ? null : FIELD_CATEGORY.get(field);
    }

}
