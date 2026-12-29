package cn.iocoder.yudao.module.ome.service.device;

/**
 * 设备影子状态枚举 -> 展示文案的统一转换，供 App 接口与运营后台共用，
 * 避免各处各写一套 displayXxx 规则导致展示口径不一致。
 */
public final class OmeDeviceDisplayUtils {

    private OmeDeviceDisplayUtils() {
    }

    public static String powerSource(String powerSource) {
        return "battery".equals(powerSource) ? "电池供电" : "USB 常供电";
    }

    public static String wifi(Integer rssi, boolean online) {
        if (!online) {
            return "离线";
        }
        if (rssi == null || rssi >= -60) {
            return "良好";
        }
        if (rssi >= -75) {
            return "一般";
        }
        return "较差";
    }

    public static String door(String doorState) {
        if ("open".equals(doorState)) {
            return "开启";
        }
        if ("closed".equals(doorState)) {
            return "已关闭";
        }
        return "未知";
    }

    public static String install(String status) {
        if ("ok".equals(status)) {
            return "已通过";
        }
        if ("fail".equals(status)) {
            return "未通过";
        }
        if ("pending".equals(status)) {
            return "待检测";
        }
        return "需复检";
    }

    public static String quality(String code) {
        if (code == null) {
            return "未知";
        }
        return switch (code) {
            case "normal" -> "正常";
            case "dirty" -> "轻微油污";
            case "abnormal" -> "异常";
            case "unknown" -> "未知";
            default -> code;
        };
    }

    public static String installResult(String result, Boolean cameraOk) {
        if (result == null) {
            return Boolean.TRUE.equals(cameraOk) ? "通过" : "未通过";
        }
        return switch (result) {
            case "pass" -> "通过";
            case "fail" -> "未通过";
            case "recheck" -> "需复检";
            default -> result;
        };
    }
}
