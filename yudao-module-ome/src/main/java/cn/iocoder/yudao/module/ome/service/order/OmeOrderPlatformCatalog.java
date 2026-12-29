package cn.iocoder.yudao.module.ome.service.order;

import cn.hutool.core.util.StrUtil;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 支持的买菜平台与配送规则（演示期使用内置规则，后续可替换为渠道配置）。
 */
public final class OmeOrderPlatformCatalog {

    public record Platform(String name, BigDecimal freight, String deliveryText, String description) {
    }

    private static final Map<String, Platform> PLATFORMS = new LinkedHashMap<>();

    static {
        PLATFORMS.put("京东到家", new Platform("京东到家", new BigDecimal("0.00"),
                "预计 30-60 分钟送达", "生鲜日百一站式购齐"));
        PLATFORMS.put("美团买菜", new Platform("美团买菜", new BigDecimal("3.00"),
                "预计 30-45 分钟送达", "满 39 元免配送费"));
        PLATFORMS.put("抖音小时达", new Platform("抖音小时达", new BigDecimal("0.00"),
                "预计 1 小时内送达", "小时达专享优惠"));
        PLATFORMS.put("盒马", new Platform("盒马", new BigDecimal("0.00"),
                "预计 45 分钟送达", "鲜活水产与生鲜精选"));
    }

    private OmeOrderPlatformCatalog() {
    }

    public static Platform find(String name) {
        if (StrUtil.isBlank(name)) {
            return null;
        }
        return PLATFORMS.get(name.trim());
    }

    public static Map<String, Platform> all() {
        return PLATFORMS;
    }

    public static BigDecimal freightOf(String name, BigDecimal goodsAmount) {
        Platform platform = find(name);
        if (platform == null) {
            return BigDecimal.ZERO;
        }
        // 美团买菜满 39 元免配送费
        if ("美团买菜".equals(platform.name())
                && goodsAmount != null && goodsAmount.compareTo(new BigDecimal("39.00")) >= 0) {
            return BigDecimal.ZERO;
        }
        return platform.freight();
    }

    public static BigDecimal commissionRateOf(String name) {
        if ("美团买菜".equals(name) || "盒马".equals(name)) {
            return new BigDecimal("0.04");
        }
        return new BigDecimal("0.05");
    }

}
