package cn.iocoder.yudao.module.ome.service.voice;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.ome.controller.app.voice.vo.AppOmeVoiceTextReqVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.home.OmeHomeDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.inventory.OmeInventoryBeliefDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.voice.OmeVoiceInteractionDO;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.voice.OmeVoiceInteractionMapper;
import cn.iocoder.yudao.module.ome.enums.OmeEventTopicConstants;
import cn.iocoder.yudao.module.ome.service.admin.OmeOpsSettingService;
import cn.iocoder.yudao.module.ome.service.commerce.OmeShoppingListService;
import cn.iocoder.yudao.module.ome.service.decision.OmeDecisionService;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceSettingService;
import cn.iocoder.yudao.module.ome.service.event.OmeDomainEventPublisher;
import cn.iocoder.yudao.module.ome.service.home.OmeHomeService;
import cn.iocoder.yudao.module.ome.service.inventory.OmeInventoryBeliefService;
import cn.iocoder.yudao.module.ome.service.ops.OmeQuotaService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.HOME_NOT_EXISTS;

@Service
public class OmeVoiceServiceImpl implements OmeVoiceService {

    @Resource
    private OmeHomeService homeService;
    @Resource
    private OmeInventoryBeliefService inventoryBeliefService;
    @Resource
    private OmeDecisionService decisionService;
    @Resource
    private OmeShoppingListService shoppingListService;
    @Resource
    private OmeVoiceInteractionMapper voiceInteractionMapper;
    @Resource
    private OmeDeviceMapper deviceMapper;
    @Resource
    private OmeDomainEventPublisher eventPublisher;
    @Resource
    private OmeOpsSettingService opsSettingService;
    @Resource
    private OmeDeviceSettingService deviceSettingService;
    @Resource
    private OmeQuotaService quotaService;

    @Override
    public OmeVoiceInteractionDO handleText(Long userId, AppOmeVoiceTextReqVO reqVO) {
        long start = System.currentTimeMillis();
        List<OmeHomeDO> homes = homeService.getHomeListByUserId(userId);
        OmeHomeDO home = reqVO.getHomeId() != null
                ? homes.stream().filter(item -> item.getId().equals(reqVO.getHomeId())).findFirst()
                .orElseThrow(() -> exception(HOME_NOT_EXISTS))
                : homes.stream().findFirst()
                .orElseThrow(() -> exception(HOME_NOT_EXISTS));
        homeService.validateHomeAccess(userId, home.getId());
        // 夜间静音（22:00 - 07:00）只限制设备侧主动播报，用户在小程序主动提问仍返回答案
        boolean nightQuietActive = opsSettingService.isNightQuietActive();
        if (reqVO.getDeviceId() != null) {
            nightQuietActive = nightQuietActive && deviceSettingService.isNightMuteEnabled(reqVO.getDeviceId());
        }
        // ASR 开放句配额：超限后降级为本地模板答案
        if (!quotaService.consume(home.getId(), "asr")) {
            OmeVoiceInteractionDO interaction = OmeVoiceInteractionDO.builder()
                    .homeId(home.getId())
                    .deviceId(reqVO.getDeviceId())
                    .sessionId(reqVO.getSessionId())
                    .userId(userId)
                    .asrText(reqVO.getText())
                    .intent("degraded")
                    .toolsJson("[]")
                    .responseText("本月云端语音配额已用尽，已降级为本地模板答案。你仍可以在首页查看库存，或下月自动恢复后再提问。")
                    .result("quota_degraded")
                    .latencyMs((int) (System.currentTimeMillis() - start))
                    .confirmed(false)
                    .build();
            voiceInteractionMapper.insert(interaction);
            eventPublisher.publish(OmeEventTopicConstants.VOICE_INTERACTION, null, Map.of(
                    "interactionId", interaction.getId(), "intent", interaction.getIntent()));
            return interaction;
        }
        String text = StrUtil.blankToDefault(reqVO.getText(), "").trim();
        String intent;
        String tools;
        String response;
        String result = "answered";
        // 购买确认优先：有待确认请求时，用户的“要/不要”直接决定是否加入购物车
        Map<String, Object> pending = shoppingListService.getPending(userId, home.getId());
        if (pending != null && text.length() <= 20 && isNegativeReply(text)) {
            shoppingListService.cancelPurchase(userId, home.getId(), toLong(pending.get("id")));
            intent = "purchase_confirm";
            tools = "cancel_purchase";
            response = "好的，暂不加入购物车，不会下单。";
        } else if (pending != null && text.length() <= 20 && isAffirmativeReply(text)) {
            List<String> items = toNameList(pending.get("items"));
            shoppingListService.confirmPurchase(userId, home.getId(), toLong(pending.get("id")));
            intent = "purchase_confirm";
            tools = "confirm_purchase";
            result = "list_updated";
            response = "已将" + (items.isEmpty() ? "食材" : String.join("、", items))
                    + "加入购物车，没有提交订单，可前往购物车查看或自行结算。";
        } else if (StrUtil.containsAny(text, "今晚吃什么", "今天吃什么", "吃什么", "推荐")) {
            intent = "recommend_meal";
            tools = "recommend_meal";
            List<Map<String, Object>> suggestions = decisionService.dailySuggestions(userId, home.getId());
            if (suggestions.isEmpty()) {
                response = "暂时没有搭配建议，先把冰箱里的食材确认一下吧。";
            } else {
                Map<String, Object> first = suggestions.get(0);
                String title = String.valueOf(first.getOrDefault("title", ""));
                Object reason = first.get("reason");
                response = "今晚建议：" + title + (reason == null ? "" : "（" + reason + "）");
            }
        } else if (StrUtil.containsAny(text, "还有", "剩", "有没有", "哪些", "什么食材", "什么菜")) {
            intent = "inventory_query";
            tools = "query_inventory";
            List<OmeInventoryBeliefDO> inventory = inventoryBeliefService.getInventory(userId, home.getId(), null);
            response = inventory.isEmpty() ? "当前还没有确认的食材记录，可以先在首页补录，或等识别完成后再问我。"
                    : "冰箱里目前有：" + inventory.stream().map(OmeInventoryBeliefDO::getName).collect(Collectors.joining("、"));
        } else if (StrUtil.containsAny(text, "想吃", "想做", "能做", "炒", "做菜", "菜谱")) {
            intent = "dish_check";
            tools = "check_dish";
            String dish = extractDish(text);
            Map<String, Object> check = decisionService.checkDish(userId, home.getId(), dish);
            List<String> needed = toNameList(check.get("needed"));
            List<String> present = toNameList(check.get("present"));
            List<String> missing = toNameList(check.get("missing"));
            if (needed.isEmpty()) {
                response = "暂时还没有「" + dish + "」的食材规则，可以换成辣椒炒肉、番茄炒蛋或青菜豆腐汤试试，也可以先问冰箱里还有什么。";
            } else if (missing.isEmpty()) {
                response = "现有食材可以做「" + dish + "」，需要" + String.join("、", needed) + "，都已具备。";
            } else {
                // 购买前必须先询问用户：这里只生成待确认请求，不写入购物车
                shoppingListService.requestPurchase(userId, home.getId(), missing, "dish");
                response = "「" + dish + "」需要" + String.join("、", needed)
                        + "，已有" + (present.isEmpty() ? "无" : String.join("、", present))
                        + "，缺少" + String.join("、", missing)
                        + "。要我把缺少的食材加入购物车吗？确认后只加入购物车，不会下单。";
                result = "awaiting_confirm";
            }
        } else if (StrUtil.containsAny(text, "帮我买", "帮我购买", "帮我补货", "购买", "买点", "买一些", "补货",
                "加入购物车", "加购物车", "加购", "买食材", "买菜", "买")) {
            intent = "purchase_confirm";
            tools = "request_purchase";
            List<String> items = new ArrayList<>();
            String matchedDish = matchKnownDish(text);
            if (matchedDish != null) {
                Map<String, Object> check = decisionService.checkDish(userId, home.getId(), matchedDish);
                items.addAll(toNameList(check.get("missing")));
                if (items.isEmpty()) {
                    response = "现有食材已经可以做「" + matchedDish + "」了，不需要再买。";
                } else {
                    response = null;
                }
            } else {
                items.addAll(extractPurchaseItems(text));
                response = null;
            }
            if (response == null) {
                if (!items.isEmpty()) {
                    shoppingListService.requestPurchase(userId, home.getId(), items, "voice");
                    response = "要我把「" + String.join("、", items) + "」加入购物车吗？确认后只加入购物车，不会下单。";
                    result = "awaiting_confirm";
                } else {
                    response = "你想买哪些食材？告诉我名称，我会先跟你确认后加入购物车。";
                }
            }
        } else {
            intent = "unknown";
            tools = "";
            response = "我可以帮你查冰箱里还有什么、今晚吃什么，或者看看某道菜缺什么食材。";
        }
        if (nightQuietActive) {
            response = response + "（夜间静音中，设备端不主动播报）";
        }
        OmeVoiceInteractionDO interaction = OmeVoiceInteractionDO.builder()
                .homeId(home.getId())
                .deviceId(reqVO.getDeviceId())
                .sessionId(reqVO.getSessionId())
                .userId(userId)
                .asrText(text)
                .intent(intent)
                .toolsJson(StrUtil.isBlank(tools) ? "[]" : JsonUtils.toJsonString(List.of(tools)))
                .responseText(response)
                .result(result)
                .latencyMs((int) (System.currentTimeMillis() - start))
                .confirmed(false)
                .build();
        voiceInteractionMapper.insert(interaction);
        eventPublisher.publish(OmeEventTopicConstants.VOICE_INTERACTION, null, Map.of(
                "interactionId", interaction.getId(), "intent", intent));
        return interaction;
    }

    @Override
    public List<OmeVoiceInteractionDO> listInteractions(Long userId, Long homeId, Integer limit) {
        int safeLimit = limit == null || limit <= 0 ? 20 : Math.min(limit, 50);
        if (homeId != null) {
            homeService.validateHomeAccess(userId, homeId);
            List<Long> homeDeviceIds = deviceMapper.selectListByHomeId(homeId).stream()
                    .map(OmeDeviceDO::getId)
                    .collect(Collectors.toList());
            return voiceInteractionMapper.selectList(new LambdaQueryWrapper<OmeVoiceInteractionDO>()
                    .and(wrapper -> {
                        if (!homeDeviceIds.isEmpty()) {
                            wrapper.in(OmeVoiceInteractionDO::getDeviceId, homeDeviceIds)
                                    .or(inner -> inner.eq(OmeVoiceInteractionDO::getUserId, userId)
                                            .eq(OmeVoiceInteractionDO::getHomeId, homeId));
                        } else {
                            wrapper.eq(OmeVoiceInteractionDO::getUserId, userId)
                                    .eq(OmeVoiceInteractionDO::getHomeId, homeId);
                        }
                    })
                    .orderByDesc(OmeVoiceInteractionDO::getCreateTime)
                    .orderByDesc(OmeVoiceInteractionDO::getId)
                    .last("LIMIT " + safeLimit));
        }
        List<Long> homeIds = homeService.getHomeListByUserId(userId).stream()
                .map(OmeHomeDO::getId)
                .collect(Collectors.toList());
        List<Long> deviceIds = homeIds.isEmpty() ? List.of()
                : deviceMapper.selectListByHomeIds(homeIds).stream()
                .map(OmeDeviceDO::getId)
                .collect(Collectors.toList());
        return voiceInteractionMapper.selectList(new LambdaQueryWrapper<OmeVoiceInteractionDO>()
                .and(wrapper -> {
                    wrapper.eq(OmeVoiceInteractionDO::getUserId, userId);
                    if (!deviceIds.isEmpty()) {
                        wrapper.or().in(OmeVoiceInteractionDO::getDeviceId, deviceIds);
                    }
                })
                .orderByDesc(OmeVoiceInteractionDO::getCreateTime)
                .orderByDesc(OmeVoiceInteractionDO::getId)
                .last("LIMIT " + safeLimit));
    }

    private String extractDish(String text) {
        for (String dish : List.of("辣椒炒肉", "番茄炒蛋", "青菜豆腐汤")) {
            if (text.contains(dish)) {
                return dish;
            }
        }
        for (String prefix : List.of("想吃", "想做")) {
            if (text.contains(prefix)) {
                String dish = text.substring(text.indexOf(prefix) + prefix.length());
                dish = dish.replaceAll("[。！？?,.，\\s]", "");
                return StrUtil.blankToDefault(dish, "这道菜");
            }
        }
        return text.replaceAll("[。！？?,.，\\s]", "");
    }

    private List<String> toNameList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream().map(String::valueOf).toList();
    }

    private Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private boolean isNegativeReply(String text) {
        return StrUtil.containsAny(text, "不要", "不用", "不买", "不需要", "不加", "取消", "算了",
                "别买", "别加", "先不", "暂不", "不下单", "不同意");
    }

    private boolean isAffirmativeReply(String text) {
        return StrUtil.containsAny(text, "要", "好的", "好吧", "好", "可以", "没问题", "行", "确认", "同意",
                "买吧", "买", "加入购物车", "加购物车", "加购", "是的", "对", "嗯");
    }

    private String matchKnownDish(String text) {
        for (String dish : List.of("辣椒炒肉", "番茄炒蛋", "青菜豆腐汤")) {
            if (text.contains(dish)) {
                return dish;
            }
        }
        return null;
    }

    /**
     * 从“帮我买猪肉和辣椒”类语句中提取食材名称。
     */
    private List<String> extractPurchaseItems(String text) {
        String cleaned = text;
        for (String keyword : List.of("不想买", "不要", "不用", "不需要", "不买", "先不", "暂不", "别",
                "帮我购买", "帮我买", "帮忙买", "请帮我", "加入购物车", "加购物车", "加购", "购买",
                "买一些", "买点", "买菜", "买食材", "买", "补货", "帮我", "请", "一下", "一些", "一点",
                "食材", "东西", "吧", "呀", "呢", "谢谢")) {
            cleaned = cleaned.replace(keyword, " ");
        }
        cleaned = cleaned.replaceAll("[。！？?,.，;；:：]", " ");
        List<String> items = new java.util.ArrayList<>();
        for (String part : cleaned.split("[、\\s和跟及]+")) {
            String name = part.trim();
            if (name.isEmpty() || name.length() > 8) {
                continue;
            }
            items.add(name);
        }
        return items.stream().distinct().toList();
    }
}
