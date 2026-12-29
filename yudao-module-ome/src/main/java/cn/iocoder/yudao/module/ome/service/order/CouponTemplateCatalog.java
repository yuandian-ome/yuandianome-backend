package cn.iocoder.yudao.module.ome.service.order;

import java.math.BigDecimal;
import java.util.List;

/**
 * 领券中心内置活动。
 */
public final class CouponTemplateCatalog {

    public record Template(String id, String platform, String title, BigDecimal amount,
                           BigDecimal threshold, int expireDays, String description) {
    }

    public static final List<Template> TEMPLATES = List.of(
            new Template("jd_30_5", "京东到家", "满30减5元券",
                    new BigDecimal("5.00"), new BigDecimal("30.00"), 30, "京东到家生鲜全品类可用"),
            new Template("douyin_20_3", "抖音小时达", "满20减3元券",
                    new BigDecimal("3.00"), new BigDecimal("20.00"), 15, "小时达专享立减"),
            new Template("meituan_39_8", "美团买菜", "满39减8元券",
                    new BigDecimal("8.00"), new BigDecimal("39.00"), 30, "美团买菜下单立减"),
            new Template("hema_35_6", "盒马", "满35减6元券",
                    new BigDecimal("6.00"), new BigDecimal("35.00"), 30, "盒马生鲜专享"),
            new Template("jd_free_4", "京东到家", "4元无门槛券",
                    new BigDecimal("4.00"), BigDecimal.ZERO, 7, "限时无门槛立减")
    );

    private CouponTemplateCatalog() {
    }

    public static Template findById(String id) {
        if (id == null) {
            return null;
        }
        return TEMPLATES.stream().filter(item -> item.id().equals(id)).findFirst().orElse(null);
    }

}
