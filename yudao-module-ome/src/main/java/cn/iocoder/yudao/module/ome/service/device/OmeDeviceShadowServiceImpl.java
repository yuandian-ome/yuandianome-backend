package cn.iocoder.yudao.module.ome.service.device;

import cn.hutool.core.util.BooleanUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceShadowDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeInstallCheckDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceShadowMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeInstallCheckMapper;
import cn.iocoder.yudao.module.ome.framework.config.OmeProperties;
import cn.iocoder.yudao.module.ome.service.home.OmeHomeService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.DEVICE_NOT_EXISTS;

@Service
@Validated
public class OmeDeviceShadowServiceImpl implements OmeDeviceShadowService {

    @Resource
    private OmeDeviceShadowMapper shadowMapper;
    @Resource
    private OmeInstallCheckMapper installCheckMapper;
    @Resource
    private OmeDeviceMapper deviceMapper;
    @Resource
    private OmeHomeService homeService;
    @Resource
    private OmeProperties omeProperties;

    private void validateDeviceAccess(Long userId, Long deviceId) {
        OmeDeviceDO device = deviceMapper.selectById(deviceId);
        if (device == null) {
            throw exception(DEVICE_NOT_EXISTS);
        }
        homeService.validateHomeAccess(userId, device.getHomeId());
    }

    @Override
    public OmeDeviceShadowDO getOrCreateShadow(Long deviceId) {
        OmeDeviceShadowDO shadow = shadowMapper.selectByDeviceId(deviceId);
        if (shadow != null) {
            return shadow;
        }
        shadow = OmeDeviceShadowDO.builder()
                .deviceId(deviceId)
                .online(false)
                .doorState("unknown")
                .installStatus("pending")
                .version(0)
                .desiredJson("{}")
                .reportedJson("{}")
                .build();
        shadowMapper.insert(shadow);
        return shadow;
    }

    @Override
    public OmeDeviceShadowDO getShadow(Long userId, Long deviceId) {
        validateDeviceAccess(userId, deviceId);
        return getOrCreateShadow(deviceId);
    }

    @Override
    public boolean isOnline(OmeDeviceDO device, OmeDeviceShadowDO shadow) {
        // 唯一真相源：设备影子。shadow.online 只在 markHeartbeat / markOffline 维护；
        // 超时判定统一由 heartbeatTimeoutSeconds 控制，不再参考设备主表的冗余在线列。
        if (shadow == null || !Boolean.TRUE.equals(shadow.getOnline())) {
            return false;
        }
        LocalDateTime last = shadow.getLastHeartbeatAt();
        if (last == null) {
            return true;
        }
        return Duration.between(last, LocalDateTime.now()).getSeconds() <= heartbeatTimeoutSeconds();
    }

    @Override
    public int heartbeatTimeoutSeconds() {
        Integer timeout = omeProperties.getDevice().getHeartbeatTimeoutSeconds();
        return timeout == null || timeout <= 0 ? 120 : timeout;
    }

    @Override
    public long heartbeatAgeSeconds(OmeDeviceShadowDO shadow) {
        if (shadow == null || shadow.getLastHeartbeatAt() == null) {
            return -1L;
        }
        return Math.max(0L, Duration.between(shadow.getLastHeartbeatAt(), LocalDateTime.now()).getSeconds());
    }

    @Override
    public List<OmeDeviceShadowDO> listOnlineShadows() {
        return shadowMapper.selectList(new LambdaQueryWrapperX<OmeDeviceShadowDO>()
                .eq(OmeDeviceShadowDO::getOnline, true));
    }

    @Override
    public void markHeartbeat(Long deviceId, String doorState, String powerSource, Integer battery, String reportedJson,
                              Integer wifiRssi, Integer tofCm, String firmware,
                              Integer storagePct, String cameraStatus, String micStatus, String speakerStatus) {
        OmeDeviceShadowDO shadow = getOrCreateShadow(deviceId);
        OmeDeviceShadowDO update = new OmeDeviceShadowDO();
        update.setId(shadow.getId());
        update.setOnline(true);
        update.setLastHeartbeatAt(LocalDateTime.now());
        if (doorState != null) {
            update.setDoorState(doorState);
        }
        if (powerSource != null) {
            update.setPowerSource(powerSource);
        }
        if (battery != null) {
            update.setBattery(battery);
        }
        if (wifiRssi != null) {
            update.setWifiRssi(wifiRssi);
        }
        if (tofCm != null) {
            update.setTofCm(tofCm);
        }
        if (storagePct != null) {
            update.setStoragePct(Math.max(0, Math.min(100, storagePct)));
        }
        String camera = normalizeQuality(cameraStatus, true);
        if (camera != null) {
            update.setCameraStatus(camera);
        }
        String mic = normalizeQuality(micStatus, false);
        if (mic != null) {
            update.setMicStatus(mic);
        }
        String speaker = normalizeQuality(speakerStatus, false);
        if (speaker != null) {
            update.setSpeakerStatus(speaker);
        }
        if (reportedJson != null) {
            update.setReportedJson(reportedJson);
        }
        update.setVersion(shadow.getVersion() == null ? 1 : shadow.getVersion() + 1);
        shadowMapper.updateById(update);
        // 固件版本仍落在设备主表；在线状态只由影子维护，不再双写设备主表
        if (cn.hutool.core.util.StrUtil.isNotBlank(firmware)) {
            OmeDeviceDO deviceUpdate = new OmeDeviceDO();
            deviceUpdate.setId(deviceId);
            deviceUpdate.setFirmware(firmware.trim());
            deviceMapper.updateById(deviceUpdate);
        }
    }

    /** 白名单归一化设备上报的状态枚举，阻止未知值写入影子。 */
    private String normalizeQuality(String value, boolean allowDirty) {
        if (value == null) {
            return null;
        }
        String code = value.trim().toLowerCase();
        if ("normal".equals(code) || "abnormal".equals(code) || "unknown".equals(code)) {
            return code;
        }
        if (allowDirty && "dirty".equals(code)) {
            return code;
        }
        return null;
    }

    @Override
    public void markOffline(Long deviceId) {
        OmeDeviceShadowDO shadow = getOrCreateShadow(deviceId);
        OmeDeviceShadowDO update = new OmeDeviceShadowDO();
        update.setId(shadow.getId());
        update.setOnline(false);
        update.setVersion(shadow.getVersion() == null ? 1 : shadow.getVersion() + 1);
        shadowMapper.updateById(update);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public OmeInstallCheckDO installCheck(Long userId, Long deviceId, OmeInstallCheckDO req) {
        validateDeviceAccess(userId, deviceId);
        boolean ok = BooleanUtil.isTrue(req.getCameraOk())
                && BooleanUtil.isTrue(req.getTofOk())
                && BooleanUtil.isTrue(req.getMicOk())
                && BooleanUtil.isTrue(req.getSpeakerOk())
                && BooleanUtil.isTrue(req.getNetworkOk());
        OmeInstallCheckDO check = OmeInstallCheckDO.builder()
                .deviceId(deviceId)
                .cameraOk(req.getCameraOk())
                .tofOk(req.getTofOk())
                .micOk(req.getMicOk())
                .speakerOk(req.getSpeakerOk())
                .networkOk(req.getNetworkOk())
                .resultJson(req.getResultJson() != null ? req.getResultJson() : JsonUtils.toJsonString(req))
                .result(ok ? "pass" : "fail")
                .build();
        installCheckMapper.insert(check);
        OmeDeviceShadowDO shadow = getOrCreateShadow(deviceId);
        OmeDeviceShadowDO update = new OmeDeviceShadowDO();
        update.setId(shadow.getId());
        update.setInstallStatus(ok ? "ok" : "fail");
        update.setVersion(shadow.getVersion() == null ? 1 : shadow.getVersion() + 1);
        shadowMapper.updateById(update);
        return check;
    }

    @Override
    public void enqueueCommand(Long userId, Long deviceId, String commandJson) {
        validateDeviceAccess(userId, deviceId);
        OmeDeviceShadowDO shadow = getOrCreateShadow(deviceId);
        OmeDeviceShadowDO update = new OmeDeviceShadowDO();
        update.setId(shadow.getId());
        update.setDesiredJson(commandJson);
        update.setVersion(shadow.getVersion() == null ? 1 : shadow.getVersion() + 1);
        shadowMapper.updateById(update);
    }
}
