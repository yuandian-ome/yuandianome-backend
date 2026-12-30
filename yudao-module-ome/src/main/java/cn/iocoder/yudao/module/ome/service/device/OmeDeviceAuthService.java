package cn.iocoder.yudao.module.ome.service.device;

import java.time.LocalDateTime;

/**
 * 设备接入认证：每设备独立密钥优先，未配置独立密钥时按配置回退共享密钥。
 */
public interface OmeDeviceAuthService {

    /**
     * 按设备序列号校验 X-Ome-Device-Secret。
     */
    void checkDeviceSecretBySn(String deviceSn, String secret);

    /**
     * 按设备编号校验 X-Ome-Device-Secret。
     */
    void checkDeviceSecretById(Long deviceId, String secret);

    /**
     * 同时允许 deviceSn / deviceId 定位设备；两者都传时必须指向同一台设备。
     */
    void checkDeviceSecret(String deviceSn, Long deviceId, String secret);

    /**
     * 为设备签发/重置独立密钥，旧的独立密钥立即失效。明文仅本次返回，不落库。
     */
    DeviceSecretResult resetDeviceSecret(Long deviceId);

    record DeviceSecretResult(Long deviceId, String sn, String deviceSecret, LocalDateTime updatedAt) {
    }

}
