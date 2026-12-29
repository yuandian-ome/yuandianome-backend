package cn.iocoder.yudao.module.ome.service.device;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceSelfCheckDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceShadowDO;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceSelfCheckMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.validation.annotation.Validated;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@Validated
public class OmeDeviceDiagnosticsServiceImpl implements OmeDeviceDiagnosticsService {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final String STATUS_OK = "ok";
    private static final String STATUS_WARN = "warn";
    private static final String STATUS_FAIL = "fail";
    private static final String STATUS_UNKNOWN = "unknown";

    @Resource
    private OmeDeviceService deviceService;
    @Resource
    private OmeDeviceShadowService shadowService;
    @Resource
    private OmeDeviceSelfCheckMapper selfCheckMapper;

    @Override
    public Map<String, Object> selfCheck(Long userId, Long deviceId) {
        OmeDeviceDO device = deviceService.validateDeviceAccess(userId, deviceId);
        OmeDeviceShadowDO shadow = shadowService.getOrCreateShadow(deviceId);
        LocalDateTime now = LocalDateTime.now();
        boolean online = shadowService.isOnline(device, shadow);
        long ageSeconds = shadowService.heartbeatAgeSeconds(shadow);
        int timeout = shadowService.heartbeatTimeoutSeconds();

        List<Map<String, Object>> checks = new ArrayList<>();

        // 1. 在线状态
        if (online) {
            String detail = ageSeconds >= 0
                    ? (ageSeconds < 60 ? "心跳正常，刚刚上报" : "心跳正常，最近心跳 " + relativeTime(ageSeconds))
                    : "心跳正常";
            checks.add(checkItem("online", "在线状态", STATUS_OK, "在线", detail));
        } else {
            String detail = ageSeconds >= 0
                    ? "最近心跳 " + relativeTime(ageSeconds) + "，超过 " + timeout + " 秒未上报"
                    : "设备未上报心跳";
            checks.add(checkItem("online", "在线状态", STATUS_FAIL, "离线",
                    detail + "，请确认设备已通电并检查家中 WiFi"));
        }

        // 2. WiFi 信号
        Integer rssi = shadow.getWifiRssi();
        if (rssi == null) {
            checks.add(checkItem("wifi", "WiFi 信号", online ? STATUS_UNKNOWN : STATUS_FAIL,
                    online ? "未上报" : "无信号",
                    online ? "设备上报信号强度后会自动更新" : "设备离线，无法获取 WiFi 信号"));
        } else if (rssi >= -60) {
            checks.add(checkItem("wifi", "WiFi 信号", STATUS_OK, "良好", "信号强度 " + rssi + " dBm"));
        } else if (rssi >= -75) {
            checks.add(checkItem("wifi", "WiFi 信号", STATUS_WARN, "一般",
                    "信号强度 " + rssi + " dBm，建议让设备靠近路由器"));
        } else {
            checks.add(checkItem("wifi", "WiFi 信号", STATUS_FAIL, "较弱",
                    "信号强度 " + rssi + " dBm，容易断连，请缩短设备与路由器的距离"));
        }

        // 3. 供电
        String powerSource = shadow.getPowerSource();
        if (StrUtil.isBlank(powerSource)) {
            checks.add(checkItem("power", "供电", STATUS_UNKNOWN, "未上报", "设备联网后会自动上报供电状态"));
        } else if ("battery".equalsIgnoreCase(powerSource)) {
            Integer battery = shadow.getBattery();
            if (battery == null) {
                checks.add(checkItem("power", "供电", STATUS_WARN, "电池供电", "电池电量未上报，请确认供电是否稳定"));
            } else if (battery <= 20) {
                checks.add(checkItem("power", "供电", STATUS_FAIL, "电池供电 " + battery + "%",
                        "电量较低，请尽快接入 USB 供电"));
            } else if (battery <= 40) {
                checks.add(checkItem("power", "供电", STATUS_WARN, "电池供电 " + battery + "%",
                        "建议接入 USB 常供电"));
            } else {
                checks.add(checkItem("power", "供电", STATUS_OK, "电池供电 " + battery + "%", "电量充足"));
            }
        } else {
            checks.add(checkItem("power", "供电", STATUS_OK, "USB 常供电", "供电正常"));
        }

        // 4. 摄像头 / 喇叭 / 麦克风（智能检测重点检查音频器件）
        checks.add(statusCheck("camera", "摄像头", shadow.getCameraStatus(),
                "摄像头画面采集正常", "镜头可能有油污，建议擦拭镜头",
                "摄像头状态异常，请重启设备或联系售后", "摄像头状态未上报，设备联网后会自动检测"));
        checks.add(statusCheck("speaker", "喇叭", shadow.getSpeakerStatus(),
                "喇叭播放正常", "喇叭状态异常，请重启设备或联系售后",
                "喇叭状态异常，请重启设备或联系售后", "喇叭未启用或未上报，开启喇叭插件后会自动检测"));
        checks.add(statusCheck("mic", "麦克风", shadow.getMicStatus(),
                "麦克风收音正常", "麦克风状态异常，请重启设备或联系售后",
                "麦克风状态异常，请重启设备或联系售后", "麦克风状态未上报，设备联网后会自动检测"));

        // 5. 存储余量
        Integer storagePct = shadow.getStoragePct();
        if (storagePct == null) {
            checks.add(checkItem("storage", "存储空间", STATUS_UNKNOWN, "未上报", "设备上报后会自动显示"));
        } else if (storagePct >= 50) {
            checks.add(checkItem("storage", "存储空间", STATUS_OK, "余量 " + storagePct + "%", "存储空间充足"));
        } else if (storagePct >= 20) {
            checks.add(checkItem("storage", "存储空间", STATUS_WARN, "余量 " + storagePct + "%",
                    "建议清理历史录像，释放存储空间"));
        } else {
            checks.add(checkItem("storage", "存储空间", STATUS_FAIL, "余量 " + storagePct + "%",
                    "存储空间不足，请尽快清理或更换存储卡"));
        }

        // 6. 门状态
        String doorState = shadow.getDoorState();
        if ("closed".equals(doorState)) {
            checks.add(checkItem("door", "门状态", STATUS_OK, "已关闭", "冷藏门已关闭"));
        } else if ("open".equals(doorState)) {
            checks.add(checkItem("door", "门状态", STATUS_WARN, "开启", "冷藏门长时间开启会报警，请及时关闭"));
        } else {
            checks.add(checkItem("door", "门状态", STATUS_UNKNOWN, "未上报", "开关门一次后会自动记录"));
        }

        // 7. TOF 门传感器：关门读数应在 1-4cm 范围内
        Integer tofCm = shadow.getTofCm();
        if (tofCm == null || tofCm <= 0) {
            checks.add(checkItem("tof", "TOF 传感器", STATUS_UNKNOWN, "未上报", "关门读数上报后会自动校验"));
        } else if ("open".equals(doorState)) {
            checks.add(checkItem("tof", "TOF 传感器", STATUS_WARN, "门开启中 " + tofCm + " cm",
                    "当前门处于开启状态，关门后读数应回到 1–4cm"));
        } else if (tofCm >= 1 && tofCm <= 4) {
            checks.add(checkItem("tof", "TOF 传感器", STATUS_OK, tofCm + " cm", "关门读数在 1–4cm 正常范围内"));
        } else {
            checks.add(checkItem("tof", "TOF 传感器", STATUS_WARN, tofCm + " cm",
                    "读数偏离关门 1–4cm 建议范围，请确认门已关严并检查传感器安装位置"));
        }

        // 8. 固件版本
        if (StrUtil.isBlank(device.getFirmware())) {
            checks.add(checkItem("firmware", "固件版本", STATUS_UNKNOWN, "未上报", "设备上报固件版本后会自动显示"));
        } else {
            checks.add(checkItem("firmware", "固件版本", STATUS_OK, device.getFirmware(), "固件版本已上报"));
        }

        int passCount = 0;
        int warnCount = 0;
        int failCount = 0;
        int unknownCount = 0;
        for (Map<String, Object> item : checks) {
            String status = String.valueOf(item.get("status"));
            switch (status) {
                case STATUS_OK -> passCount++;
                case STATUS_WARN -> warnCount++;
                case STATUS_FAIL -> failCount++;
                default -> unknownCount++;
            }
        }

        String overall;
        String summary;
        if (failCount > 0) {
            overall = STATUS_FAIL;
            summary = "发现 " + failCount + " 项异常，请按建议处理";
        } else if (warnCount > 0) {
            overall = STATUS_WARN;
            summary = "发现 " + warnCount + " 项需要关注";
        } else if (passCount > 0) {
            overall = STATUS_OK;
            summary = unknownCount > 0 ? "设备在线，部分检测项尚未上报" : "设备状态良好";
        } else {
            overall = STATUS_WARN;
            summary = "暂未获取到足够的设备上报信息";
        }

        OmeDeviceSelfCheckDO record = OmeDeviceSelfCheckDO.builder()
                .deviceId(deviceId)
                .overall(overall)
                .passCount(passCount)
                .warnCount(warnCount)
                .failCount(failCount)
                .summary(summary)
                .itemsJson(JsonUtils.toJsonString(checks))
                .build();
        selfCheckMapper.insert(record);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deviceId", deviceId);
        result.put("checkedAt", now.format(TIME_FMT));
        result.put("overall", overall);
        result.put("summary", summary);
        result.put("passCount", passCount);
        result.put("warnCount", warnCount);
        result.put("failCount", failCount);
        result.put("unknownCount", unknownCount);
        result.put("online", online);
        result.put("checks", checks);
        return result;
    }

    @Override
    public Map<String, Object> latestSelfCheck(Long userId, Long deviceId) {
        OmeDeviceDO device = deviceService.validateDeviceAccess(userId, deviceId);
        OmeDeviceSelfCheckDO record = selfCheckMapper.selectLatestByDeviceId(deviceId);
        return record == null ? null : toSelfCheckResult(device, record);
    }

    private Map<String, Object> toSelfCheckResult(OmeDeviceDO device, OmeDeviceSelfCheckDO record) {
        List<Map<String, Object>> checks = parseChecks(record.getItemsJson());
        LocalDateTime checkedAt = record.getCreateTime();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deviceId", record.getDeviceId());
        result.put("checkedAt", checkedAt == null ? null : checkedAt.format(TIME_FMT));
        result.put("overall", record.getOverall());
        result.put("summary", record.getSummary());
        result.put("passCount", record.getPassCount() == null ? 0 : record.getPassCount());
        result.put("warnCount", record.getWarnCount() == null ? 0 : record.getWarnCount());
        result.put("failCount", record.getFailCount() == null ? 0 : record.getFailCount());
        int unknownCount = 0;
        if (checks != null) {
            for (Map<String, Object> item : checks) {
                if (STATUS_UNKNOWN.equals(String.valueOf(item.get("status")))) {
                    unknownCount++;
                }
            }
        }
        result.put("unknownCount", unknownCount);
        result.put("online", shadowService.isOnline(device, shadowService.getOrCreateShadow(device.getId())));
        result.put("checks", checks == null ? List.of() : checks);
        return result;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> parseChecks(String itemsJson) {
        if (StrUtil.isBlank(itemsJson)) {
            return List.of();
        }
        List<Map> raw = JsonUtils.parseArray(itemsJson, Map.class);
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> checks = new ArrayList<>(raw.size());
        for (Map item : raw) {
            checks.add((Map<String, Object>) item);
        }
        return checks;
    }

    private Map<String, Object> statusCheck(String key, String label, String code, String okAdvice, String dirtyAdvice,
                                            String abnormalAdvice, String unknownAdvice) {
        if ("normal".equals(code)) {
            return checkItem(key, label, STATUS_OK, "正常", okAdvice);
        }
        if ("dirty".equals(code)) {
            return checkItem(key, label, STATUS_WARN, "需清洁", dirtyAdvice);
        }
        if ("abnormal".equals(code)) {
            return checkItem(key, label, STATUS_FAIL, "异常", abnormalAdvice);
        }
        return checkItem(key, label, STATUS_UNKNOWN, "未上报", unknownAdvice);
    }

    private Map<String, Object> checkItem(String key, String label, String status, String value, String advice) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("key", key);
        item.put("label", label);
        item.put("status", status);
        item.put("value", value);
        item.put("advice", advice == null ? "" : advice);
        return item;
    }

    private String relativeTime(long seconds) {
        if (seconds < 60) {
            return "刚刚";
        }
        if (seconds < 3600) {
            return (seconds / 60) + " 分钟前";
        }
        if (seconds < 86400) {
            return (seconds / 3600) + " 小时前";
        }
        return (seconds / 86400) + " 天前";
    }
}
