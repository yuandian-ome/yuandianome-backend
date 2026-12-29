package cn.iocoder.yudao.module.ome.service.device;

import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceShadowDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeInstallCheckDO;

import java.util.List;

public interface OmeDeviceShadowService {

    OmeDeviceShadowDO getOrCreateShadow(Long deviceId);

    OmeDeviceShadowDO getShadow(Long userId, Long deviceId);

    /**
     * 在线状态唯一判定口径：影子标记在线且最近心跳未超过超时阈值。
     * 设备列表、设备影子、智能检测、运营后台均使用该口径。
     */
    boolean isOnline(OmeDeviceDO device, OmeDeviceShadowDO shadow);

    /** 心跳超时阈值（秒），默认 120 */
    int heartbeatTimeoutSeconds();

    /** 距离最近一次心跳的秒数；从未上报返回 -1 */
    long heartbeatAgeSeconds(OmeDeviceShadowDO shadow);

    List<OmeDeviceShadowDO> listOnlineShadows();

    void markHeartbeat(Long deviceId, String doorState, String powerSource, Integer battery, String reportedJson,
                      Integer wifiRssi, Integer tofCm, String firmware,
                      Integer storagePct, String cameraStatus, String micStatus, String speakerStatus);

    /**
     * 标记设备离线（例如收到断电 last_gasp 或心跳超时）
     */
    void markOffline(Long deviceId);

    OmeInstallCheckDO installCheck(Long userId, Long deviceId, OmeInstallCheckDO req);

    void enqueueCommand(Long userId, Long deviceId, String commandJson);
}
