package cn.iocoder.yudao.module.ome.service.subscription;

import cn.iocoder.yudao.module.ome.dal.dataobject.subscription.OmeSubscriptionItemDO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 订阅方案目录：定义可开通的订阅方案、价格与订阅项目。
 * 用于 App 未订阅时展示可开通的项目清单、新开通订阅时初始化项目明细，以及存量订阅缺少明细时的兜底展示。
 */
public final class SubscriptionPlanCatalog {

    /** 云服务年订方案编码（订阅到期后的付费续订方案） */
    public static final String PLAN_CLOUD_YEAR = "cloud_year";

    /** 完整云端服务项目（首年含云 / 云服务年订共用） */
    private static final List<PlanItem> ALL_ITEMS = List.of(
            PlanItem.builder().code("cloud_recog").name("云端识别").desc("开关门自动识别食材，记录入库与取出").build(),
            PlanItem.builder().code("voice_asr").name("语音开放句").desc("开放式语音提问与播报，支持任意问法").build(),
            PlanItem.builder().code("recipe_gen").name("菜谱生成").desc("结合现有食材推荐做法与菜谱").build(),
            PlanItem.builder().code("care").name("亲情守护").desc("家人共享家庭食材状态，及时关心").build(),
            PlanItem.builder().code("alert").name("异常告警").desc("忘关门、停电等异常情况提醒").build(),
            PlanItem.builder().code("expiry").name("临期提醒").desc("食材到期前提醒，减少浪费").build(),
            PlanItem.builder().code("report").name("饮食报告").desc("按周 / 月 / 年汇总饮食情况").build()
    );

    private static final Map<String, String> ALL_FEATURES = new LinkedHashMap<>();

    static {
        for (PlanItem item : ALL_ITEMS) {
            ALL_FEATURES.put(item.getCode(), item.getName());
        }
    }

    private static final Plan CLOUD_YEAR_PLAN = Plan.builder()
            .planCode(PLAN_CLOUD_YEAR)
            .planName("云服务年订")
            .price(new BigDecimal("89.90"))
            .priceText("89.9 元/年")
            .billingCycle("year")
            .description("按年开通，开通后即可使用全部云端服务项目。")
            .items(ALL_ITEMS)
            .build();

    private static final List<Plan> PLANS = List.of(CLOUD_YEAR_PLAN);

    private SubscriptionPlanCatalog() {
    }

    /**
     * 可开通的订阅方案列表（含每个方案包含的订阅项目）。
     */
    public static List<Plan> plans() {
        return PLANS;
    }

    public static Plan getPlan(String planCode) {
        if (planCode == null) {
            return null;
        }
        return PLANS.stream()
                .filter(plan -> plan.getPlanCode().equals(planCode))
                .findFirst()
                .orElse(null);
    }

    /**
     * 返回方案默认订阅项目（未落库的临时对象，subscriptionId 可选）。
     */
    public static List<OmeSubscriptionItemDO> defaultItems(String planCode, Long subscriptionId) {
        List<OmeSubscriptionItemDO> items = new ArrayList<>();
        for (PlanItem item : ALL_ITEMS) {
            items.add(OmeSubscriptionItemDO.builder()
                    .subscriptionId(subscriptionId)
                    .featureCode(item.getCode())
                    .featureName(item.getName())
                    .enabled(true)
                    .build());
        }
        return items;
    }

    public static String featureName(String featureCode) {
        return ALL_FEATURES.getOrDefault(featureCode, featureCode);
    }

    public static Map<String, String> allFeatures() {
        return Collections.unmodifiableMap(ALL_FEATURES);
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Plan {
        /** 方案编码 */
        private String planCode;
        /** 方案名称 */
        private String planName;
        /** 价格（元） */
        private BigDecimal price;
        /** 展示价格文案 */
        private String priceText;
        /** 计费周期：year / month / none */
        private String billingCycle;
        /** 方案说明 */
        private String description;
        /** 包含的订阅项目 */
        private List<PlanItem> items;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PlanItem {
        /** 订阅项目编码 */
        private String code;
        /** 订阅项目名称 */
        private String name;
        /** 订阅项目说明 */
        private String desc;
    }

}
