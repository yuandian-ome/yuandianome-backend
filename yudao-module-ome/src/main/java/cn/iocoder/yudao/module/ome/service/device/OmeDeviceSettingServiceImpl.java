package cn.iocoder.yudao.module.ome.service.device;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.module.ome.controller.app.device.vo.AppOmeDeviceSettingSaveReqVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceSettingDO;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceSettingMapper;
import cn.iocoder.yudao.module.ome.service.admin.OmeOpsSettingService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.DEVICE_SETTING_BROADCAST_INVALID;

@Service
public class OmeDeviceSettingServiceImpl implements OmeDeviceSettingService {

    public static final String BROADCAST_NORMAL = "normal";
    public static final String BROADCAST_EXPIRY = "expiry";
    public static final String BROADCAST_QUIET = "quiet";
    public static final String BROADCAST_OFF = "off";
    public static final int DEFAULT_SPEAKER_VOLUME = 60;

    private static final List<String> BROADCAST_MODES =
            List.of(BROADCAST_NORMAL, BROADCAST_EXPIRY, BROADCAST_QUIET, BROADCAST_OFF);
    private static final long CONSENT_CACHE_TTL_NANOS = TimeUnit.SECONDS.toNanos(1);
    private final Map<Long, ConsentSnapshot> consentCache = new ConcurrentHashMap<>();

    @Resource
    private OmeDeviceSettingMapper deviceSettingMapper;
    @Resource
    private OmeOpsSettingService opsSettingService;

    @Override
    public OmeDeviceSettingDO getEffectiveSetting(Long deviceId) {
        OmeDeviceSettingDO stored = deviceId == null ? null : deviceSettingMapper.selectByDeviceId(deviceId);
        return withDefaults(deviceId, stored);
    }

    @Override
    public OmeDeviceSettingDO getOrCreateSetting(Long deviceId) {
        OmeDeviceSettingDO stored = deviceSettingMapper.selectByDeviceId(deviceId);
        if (stored != null) {
            // 补齐历史数据中可能为空的字段，保证所有消费方拿到的都是有效值
            return withDefaults(deviceId, stored);
        }
        OmeDeviceSettingDO defaults = withDefaults(deviceId, null);
        deviceSettingMapper.insert(defaults);
        return defaults;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateSetting(Long deviceId, AppOmeDeviceSettingSaveReqVO reqVO) {
        String broadcast = reqVO.getBroadcast();
        if (broadcast != null && !BROADCAST_MODES.contains(broadcast)) {
            throw exception(DEVICE_SETTING_BROADCAST_INVALID);
        }
        OmeDeviceSettingDO exists = deviceSettingMapper.selectByDeviceId(deviceId);
        OmeDeviceSettingDO current = withDefaults(deviceId, exists);
        OmeDeviceSettingDO save = OmeDeviceSettingDO.builder()
                .deviceId(deviceId)
                .broadcast(broadcast != null ? broadcast : current.getBroadcast())
                .speakerVolume(reqVO.getSpeakerVolume() != null ? reqVO.getSpeakerVolume() : current.getSpeakerVolume())
                .nightMute(reqVO.getNightMute() != null ? reqVO.getNightMute() : current.getNightMute())
                .alertDoor(reqVO.getAlertDoor() != null ? reqVO.getAlertDoor() : current.getAlertDoor())
                .alertPower(reqVO.getAlertPower() != null ? reqVO.getAlertPower() : current.getAlertPower())
                .imageConsent(reqVO.getImageConsent() != null ? reqVO.getImageConsent() : current.getImageConsent())
                .voiceConsent(reqVO.getVoiceConsent() != null ? reqVO.getVoiceConsent() : current.getVoiceConsent())
                .roommateAck(reqVO.getRoommateAck() != null ? reqVO.getRoommateAck() : current.getRoommateAck())
                .build();
        if (exists == null) {
            deviceSettingMapper.insert(save);
        } else {
            save.setId(exists.getId());
            deviceSettingMapper.updateById(save);
        }
        invalidateConsentAfterCommit(deviceId);
    }

    @Override
    public Map<String, Object> getDeviceFacingSettings(Long deviceId) {
        OmeDeviceSettingDO setting = getEffectiveSetting(deviceId);
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("broadcast", setting.getBroadcast());
        map.put("speakerVolume", setting.getSpeakerVolume());
        map.put("nightMute", setting.getNightMute());
        map.put("alertDoor", setting.getAlertDoor());
        map.put("alertPower", setting.getAlertPower());
        map.put("imageConsent", setting.getImageConsent());
        map.put("voiceConsent", setting.getVoiceConsent());
        map.put("roommateAck", setting.getRoommateAck());
        return map;
    }

    @Override
    public boolean isImageConsentEnabled(Long deviceId) {
        return consentSnapshot(deviceId).imageEnabled;
    }

    @Override
    public boolean isVoiceConsentEnabled(Long deviceId) {
        return consentSnapshot(deviceId).voiceEnabled;
    }

    private ConsentSnapshot consentSnapshot(Long deviceId) {
        if (deviceId == null) {
            OmeDeviceSettingDO setting = getEffectiveSetting(null);
            return new ConsentSnapshot(Boolean.TRUE.equals(setting.getImageConsent()),
                    Boolean.TRUE.equals(setting.getVoiceConsent()), Long.MAX_VALUE);
        }
        long now = System.nanoTime();
        ConsentSnapshot cached = consentCache.get(deviceId);
        if (cached != null && cached.expiresAtNanos > now) {
            return cached;
        }
        synchronized (consentCache) {
            now = System.nanoTime();
            cached = consentCache.get(deviceId);
            if (cached != null && cached.expiresAtNanos > now) {
                return cached;
            }
            OmeDeviceSettingDO setting = getEffectiveSetting(deviceId);
            ConsentSnapshot loaded = new ConsentSnapshot(
                    Boolean.TRUE.equals(setting.getImageConsent()),
                    Boolean.TRUE.equals(setting.getVoiceConsent()),
                    now + CONSENT_CACHE_TTL_NANOS);
            if (consentCache.size() >= 4096) {
                long cleanupTime = now;
                consentCache.entrySet().removeIf(entry -> entry.getValue().expiresAtNanos <= cleanupTime);
            }
            consentCache.put(deviceId, loaded);
            return loaded;
        }
    }

    private void invalidateConsentAfterCommit(Long deviceId) {
        if (deviceId == null) {
            return;
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            consentCache.remove(deviceId);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                consentCache.remove(deviceId);
            }
        });
    }

    private static final class ConsentSnapshot {
        private final boolean imageEnabled;
        private final boolean voiceEnabled;
        private final long expiresAtNanos;

        private ConsentSnapshot(boolean imageEnabled, boolean voiceEnabled, long expiresAtNanos) {
            this.imageEnabled = imageEnabled;
            this.voiceEnabled = voiceEnabled;
            this.expiresAtNanos = expiresAtNanos;
        }
    }

    @Override
    public boolean isNightMuteEnabled(Long deviceId) {
        return Boolean.TRUE.equals(getEffectiveSetting(deviceId).getNightMute());
    }

    @Override
    public boolean isNightQuietActive(Long deviceId) {
        if (!isNightMuteEnabled(deviceId)) {
            return false;
        }
        // 运营后台夜间静音总开关与设备端夜间静音同时开启时才进入夜间静音
        return opsSettingService.isNightQuietActive();
    }

    @Override
    public boolean isAlertEnabled(Long deviceId, String alertType) {
        OmeDeviceSettingDO setting = getEffectiveSetting(deviceId);
        if (alertType == null) {
            return true;
        }
        return switch (alertType) {
            case "offline" -> Boolean.TRUE.equals(setting.getAlertPower());
            case "door_open_timeout" -> Boolean.TRUE.equals(setting.getAlertDoor());
            default -> true;
        };
    }

    @Override
    public boolean isBroadcastAllowed(Long deviceId, String alertType, boolean critical) {
        if (isNightQuietActive(deviceId)) {
            return false;
        }
        String mode = getBroadcastMode(deviceId);
        return switch (mode) {
            case BROADCAST_NORMAL -> true;
            case BROADCAST_EXPIRY -> "expire".equals(alertType);
            case BROADCAST_QUIET, BROADCAST_OFF -> false;
            default -> "expire".equals(alertType);
        };
    }

    @Override
    public String getBroadcastMode(Long deviceId) {
        String mode = getEffectiveSetting(deviceId).getBroadcast();
        return StrUtil.isBlank(mode) || !BROADCAST_MODES.contains(mode) ? BROADCAST_EXPIRY : mode;
    }

    private OmeDeviceSettingDO withDefaults(Long deviceId, OmeDeviceSettingDO stored) {
        OmeDeviceSettingDO setting = stored == null ? new OmeDeviceSettingDO() : stored;
        if (setting.getDeviceId() == null) {
            setting.setDeviceId(deviceId);
        }
        if (StrUtil.isBlank(setting.getBroadcast()) || !BROADCAST_MODES.contains(setting.getBroadcast())) {
            setting.setBroadcast(BROADCAST_EXPIRY);
        }
        if (setting.getSpeakerVolume() == null) {
            setting.setSpeakerVolume(DEFAULT_SPEAKER_VOLUME);
        } else if (setting.getSpeakerVolume() < 0) {
            setting.setSpeakerVolume(0);
        } else if (setting.getSpeakerVolume() > 100) {
            setting.setSpeakerVolume(100);
        }
        if (setting.getNightMute() == null) {
            setting.setNightMute(true);
        }
        if (setting.getAlertDoor() == null) {
            setting.setAlertDoor(true);
        }
        if (setting.getAlertPower() == null) {
            setting.setAlertPower(true);
        }
        if (setting.getImageConsent() == null) {
            setting.setImageConsent(true);
        }
        if (setting.getVoiceConsent() == null) {
            setting.setVoiceConsent(false);
        }
        if (setting.getRoommateAck() == null) {
            setting.setRoommateAck(false);
        }
        return setting;
    }

}
