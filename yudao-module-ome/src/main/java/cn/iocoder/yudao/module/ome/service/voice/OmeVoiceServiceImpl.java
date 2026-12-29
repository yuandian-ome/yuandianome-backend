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
import cn.iocoder.yudao.module.ome.service.decision.OmeDecisionService;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceSettingService;
import cn.iocoder.yudao.module.ome.service.event.OmeDomainEventPublisher;
import cn.iocoder.yudao.module.ome.service.home.OmeHomeService;
import cn.iocoder.yudao.module.ome.service.inventory.OmeInventoryBeliefService;
import cn.iocoder.yudao.module.ome.service.ops.OmeQuotaService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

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
        if (StrUtil.containsAny(text, "今晚吃什么", "今天吃什么", "吃什么", "推荐")) {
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
                response = "「" + dish + "」需要" + String.join("、", needed)
                        + "，已有" + (present.isEmpty() ? "无" : String.join("、", present))
                        + "，缺少" + String.join("、", missing) + "。要不要补进购物清单？";
                result = "awaiting_confirm";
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
}
