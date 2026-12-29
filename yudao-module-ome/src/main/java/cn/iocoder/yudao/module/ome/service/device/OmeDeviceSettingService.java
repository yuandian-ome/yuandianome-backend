package cn.iocoder.yudao.module.ome.service.device;

import cn.iocoder.yudao.module.ome.controller.app.device.vo.AppOmeDeviceSettingSaveReqVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceSettingDO;

import java.util.Map;

/**
 * 设备功能设置 Service。
 *
 * <p>设备设置是小程序「设备设置」页、运营后台设备详情、设备端行为（语音/识别/提醒）
 * 的统一数据源，默认值对齐小程序端默认设置。</p>
 */
public interface OmeDeviceSettingService {

    /**
     * 获得设备有效设置（不存在时返回默认值，不落库）
     */
    OmeDeviceSettingDO getEffectiveSetting(Long deviceId);

    /**
     * 获得或创建设备设置记录（首次创建时按默认值落库）
     */
    OmeDeviceSettingDO getOrCreateSetting(Long deviceId);

    /**
     * 更新设备设置，未传字段保留原值
     */
    void updateSetting(Long deviceId, AppOmeDeviceSettingSaveReqVO reqVO);

    /**
     * 设备端可读取的设置结构（字段名与小程序/硬件约定一致）
     */
    Map<String, Object> getDeviceFacingSettings(Long deviceId);

    boolean isImageConsentEnabled(Long deviceId);

    boolean isVoiceConsentEnabled(Long deviceId);

    boolean isNightMuteEnabled(Long deviceId);

    /**
     * 当前是否对指定设备处于夜间静音时段（22:00 - 次日 07:00）
     */
    boolean isNightQuietActive(Long deviceId);

    /**
     * 按告警类型判断该设备是否开启对应提醒
     *
     * @param alertType 告警类型：door_open_timeout / offline 等
     */
    boolean isAlertEnabled(Long deviceId, String alertType);

    /**
     * 判断本次告警是否允许主动播报
     */
    boolean isBroadcastAllowed(Long deviceId, String alertType, boolean critical);

    String getBroadcastMode(Long deviceId);

}
