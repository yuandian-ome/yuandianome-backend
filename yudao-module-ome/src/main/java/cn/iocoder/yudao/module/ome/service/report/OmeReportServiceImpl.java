package cn.iocoder.yudao.module.ome.service.report;

import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.guard.OmeAlertEventDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.home.OmeHomeDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.home.OmeHomeMemberDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.inventory.OmeInventoryBeliefDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.observation.OmeObservationDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.report.OmeReportDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.session.OmeFridgeSessionDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.voice.OmeVoiceInteractionDO;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.guard.OmeAlertEventMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.home.OmeHomeMemberMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.inventory.OmeInventoryBeliefMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.observation.OmeObservationMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.report.OmeReportMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.session.OmeFridgeSessionMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.voice.OmeVoiceInteractionMapper;
import cn.iocoder.yudao.module.ome.service.home.OmeHomeService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class OmeReportServiceImpl implements OmeReportService {

    private static final String TYPE_WEEKLY = "weekly";
    private static final String TYPE_MONTHLY = "monthly";
    private static final String TYPE_YEARLY = "yearly";
    private static final String TYPE_CUSTOM = "custom";
    private static final int MAX_CUSTOM_RANGE_DAYS = 366;
    private static final String NOTE = "仅覆盖冷藏门/前区，未覆盖区域不计入精确盘点";
    private static final DateTimeFormatter GENERATED_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final DateTimeFormatter DAY_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    @Resource
    private OmeReportMapper reportMapper;
    @Resource
    private OmeHomeService homeService;
    @Resource
    private OmeFridgeSessionMapper sessionMapper;
    @Resource
    private OmeObservationMapper observationMapper;
    @Resource
    private OmeInventoryBeliefMapper beliefMapper;
    @Resource
    private OmeVoiceInteractionMapper voiceInteractionMapper;
    @Resource
    private OmeDeviceMapper deviceMapper;
    @Resource
    private OmeHomeMemberMapper homeMemberMapper;
    @Resource
    private OmeAlertEventMapper alertEventMapper;

    @Override
    public OmeReportDO getLatest(Long userId, Long homeId, String type) {
        Long resolved = resolveHome(userId, homeId);
        if (resolved == null) {
            return null;
        }
        String reportType = normalizeType(type);
        if (reportType != null) {
            LocalDate today = LocalDate.now();
            return switch (reportType) {
                case TYPE_MONTHLY -> buildReport(resolved, reportType, today.minusDays(29), today,
                        today.format(MONTH_FMT), "本月");
                case TYPE_YEARLY -> buildReport(resolved, reportType, today.minusDays(364), today,
                        String.valueOf(today.getYear()), "本年");
                default -> buildReport(resolved, reportType, today.minusDays(6), today,
                        isoWeek(today), "本周");
            };
        }
        return reportMapper.selectLatest(resolved, type);
    }

    @Override
    public OmeReportDO getCustom(Long userId, Long homeId, LocalDate startDate, LocalDate endDate) {
        if (startDate == null || endDate == null) {
            throw new IllegalArgumentException("自定义时间段需要同时选择开始日期和结束日期");
        }
        LocalDate today = LocalDate.now();
        if (endDate.isAfter(today)) {
            endDate = today;
        }
        if (startDate.isAfter(endDate)) {
            throw new IllegalArgumentException("开始日期不能晚于结束日期");
        }
        if (ChronoUnit.DAYS.between(startDate, endDate) + 1 > MAX_CUSTOM_RANGE_DAYS) {
            throw new IllegalArgumentException("自定义时间段最长支持 " + MAX_CUSTOM_RANGE_DAYS + " 天");
        }
        Long resolved = resolveHome(userId, homeId);
        if (resolved == null) {
            return null;
        }
        String period = startDate.format(DAY_FMT) + "~" + endDate.format(DAY_FMT);
        return buildReport(resolved, TYPE_CUSTOM, startDate, endDate, period, "该时段");
    }

    private Long resolveHome(Long userId, Long homeId) {
        Long resolved = homeId;
        if (resolved == null) {
            List<OmeHomeDO> homes = homeService.getHomeListByUserId(userId);
            if (homes.isEmpty()) {
                return null;
            }
            resolved = homes.get(0).getId();
        }
        homeService.validateHomeAccess(userId, resolved);
        return resolved;
    }

    private String normalizeType(String type) {
        if (StrUtil.isBlank(type)) {
            return TYPE_WEEKLY;
        }
        String value = type.trim().toLowerCase();
        return switch (value) {
            case "week", TYPE_WEEKLY -> TYPE_WEEKLY;
            case "month", TYPE_MONTHLY -> TYPE_MONTHLY;
            case "year", TYPE_YEARLY -> TYPE_YEARLY;
            default -> null;
        };
    }

    private OmeReportDO buildReport(Long homeId, String type, LocalDate startDate, LocalDate endDate,
                                    String period, String periodWord) {
        int rangeDays = (int) ChronoUnit.DAYS.between(startDate, endDate) + 1;
        LocalDateTime start = startDate.atStartOfDay();
        LocalDateTime endExclusive = endDate.plusDays(1).atStartOfDay();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("periodType", type);
        payload.put("periodWord", periodWord);
        payload.put("period", period);
        payload.put("rangeStart", startDate.toString());
        payload.put("rangeEnd", endDate.toString());
        payload.put("generatedAt", LocalDateTime.now().format(GENERATED_FMT));
        payload.put("rangeDays", rangeDays);
        payload.put("note", NOTE);

        // 1. 开门会话
        List<OmeFridgeSessionDO> sessions = sessionMapper.selectListByHomeIdBetween(homeId, start, endExclusive);
        int doorOpenCount = sessions.size();
        Set<LocalDate> activeDays = new LinkedHashSet<>();
        List<Long> sessionIds = new ArrayList<>();
        for (OmeFridgeSessionDO session : sessions) {
            sessionIds.add(session.getId());
            LocalDateTime openedAt = session.getOpenedAt() != null ? session.getOpenedAt() : session.getCreateTime();
            if (openedAt != null) {
                activeDays.add(openedAt.toLocalDate());
            }
        }
        payload.put("doorOpenCount", doorOpenCount);
        payload.put("activeDays", activeDays.size());

        // 2. 食材进出观测
        List<OmeObservationDO> observations = observationMapper.selectListBySessionIds(sessionIds);
        int foodInCount = 0;
        int foodOutCount = 0;
        Map<String, Integer> foodCounter = new LinkedHashMap<>();
        for (OmeObservationDO observation : observations) {
            String name = StrUtil.trim(observation.getName());
            if (StrUtil.isNotBlank(name) && !"待确认物品".equals(name)) {
                foodCounter.merge(name, 1, Integer::sum);
            }
            Map<String, Object> raw = JsonUtils.parseMap(observation.getRawJson());
            String action = raw != null ? actionOf(raw) : null;
            if ("put_in".equals(action)) {
                foodInCount++;
            } else if ("take_out".equals(action)) {
                foodOutCount++;
            }
        }
        payload.put("observationCount", observations.size());
        payload.put("foodInCount", foodInCount);
        payload.put("foodOutCount", foodOutCount);
        payload.put("foodEventCount", foodInCount + foodOutCount);

        List<Map<String, Object>> topFoods = foodCounter.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(5)
                .map(entry -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("name", entry.getKey());
                    row.put("count", entry.getValue());
                    return row;
                })
                .toList();
        payload.put("topFoods", topFoods);

        // 3. 语音互动（家庭设备产生 + 家庭成员在小程序发起）
        Set<Long> deviceIds = deviceMapper.selectListByHomeId(homeId).stream()
                .map(OmeDeviceDO::getId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Set<Long> userIds = homeMemberMapper.selectListByHomeId(homeId).stream()
                .map(OmeHomeMemberDO::getUserId)
                .filter(id -> id != null)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        int voiceCount = 0;
        if (!deviceIds.isEmpty() || !userIds.isEmpty()) {
            LambdaQueryWrapper<OmeVoiceInteractionDO> wrapper = new LambdaQueryWrapper<>();
            wrapper.ge(OmeVoiceInteractionDO::getCreateTime, start)
                    .lt(OmeVoiceInteractionDO::getCreateTime, endExclusive)
                    .and(inner -> {
                        boolean first = true;
                        if (!deviceIds.isEmpty()) {
                            inner.in(OmeVoiceInteractionDO::getDeviceId, deviceIds);
                            first = false;
                        }
                        if (!userIds.isEmpty()) {
                            if (!first) {
                                inner.or();
                            }
                            inner.in(OmeVoiceInteractionDO::getUserId, userIds);
                        }
                    });
            voiceCount = voiceInteractionMapper.selectList(wrapper).size();
        }
        payload.put("voiceCount", voiceCount);

        // 4. 周期内告警
        List<OmeAlertEventDO> alerts = alertEventMapper.selectListByHomeIdSince(homeId, start);
        int alertCount = (int) alerts.stream()
                .filter(item -> item.getCreateTime() == null || item.getCreateTime().isBefore(endExclusive))
                .count();
        payload.put("alertCount", alertCount);

        // 5. 当前库存与临期
        List<OmeInventoryBeliefDO> inventory = beliefMapper.selectListByHomeId(homeId, null);
        int activeCount = 0;
        int pendingCount = 0;
        List<String> expiringNames = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expiringLine = now.plusDays(2);
        for (OmeInventoryBeliefDO item : inventory) {
            if ("active".equals(item.getStatus())) {
                activeCount++;
            } else if ("pending_confirm".equals(item.getStatus())) {
                pendingCount++;
            }
            if (item.getExpireAt() != null && !item.getExpireAt().isAfter(expiringLine)) {
                String name = StrUtil.blankToDefault(item.getName(), "待确认食材");
                if (!expiringNames.contains(name)) {
                    expiringNames.add(name);
                }
            }
        }
        payload.put("activeInventoryCount", activeCount);
        payload.put("pendingCount", pendingCount);
        payload.put("expiringCount", expiringNames.size());
        payload.put("expiringNames", expiringNames.stream().limit(5).toList());

        // 6. 周期要点
        List<String> highlights = new ArrayList<>();
        if (doorOpenCount == 0) {
            highlights.add(periodWord + "暂无开门记录，设备联网后会自动开始记录。");
        } else {
            highlights.add(periodWord + "共开门 " + doorOpenCount + " 次，活跃 " + activeDays.size() + " 天。");
        }
        if (foodInCount + foodOutCount > 0) {
            highlights.add("识别到食材放入 " + foodInCount + " 次、拿出 " + foodOutCount + " 次。");
        } else if (!observations.isEmpty()) {
            highlights.add(periodWord + "有 " + observations.size() + " 条识别记录，但未判定出放入 / 拿出动作。");
        }
        if (!expiringNames.isEmpty()) {
            highlights.add("建议优先处理临期食材：" + String.join("、", expiringNames.stream().limit(5).toList()) + "。");
        }
        if (activeCount == 0) {
            highlights.add("当前还没有确认的库存食材，可以手动补录或等下次开门识别。");
        } else {
            highlights.add("当前在库食材 " + activeCount + " 种，待确认 " + pendingCount + " 种。");
        }
        payload.put("highlights", highlights);

        String payloadJson = JsonUtils.toJsonString(payload);
        LocalDateTime generatedAt = LocalDateTime.now();
        OmeReportDO existing = reportMapper.selectByHomeIdAndTypeAndPeriod(homeId, type, period);
        if (existing == null) {
            OmeReportDO report = OmeReportDO.builder()
                    .homeId(homeId)
                    .period(period)
                    .type(type)
                    .payloadJson(payloadJson)
                    .generatedAt(generatedAt)
                    .build();
            reportMapper.insert(report);
            return report;
        }
        OmeReportDO update = new OmeReportDO();
        update.setId(existing.getId());
        update.setPayloadJson(payloadJson);
        update.setGeneratedAt(generatedAt);
        reportMapper.updateById(update);
        existing.setPayloadJson(payloadJson);
        existing.setGeneratedAt(generatedAt);
        return existing;
    }

    private String actionOf(Map<String, Object> raw) {
        Object action = raw.get("action");
        if (action == null) {
            action = raw.get("directionHint");
        }
        return action == null ? null : String.valueOf(action);
    }

    private String isoWeek(LocalDate date) {
        WeekFields fields = WeekFields.ISO;
        int year = date.get(fields.weekBasedYear());
        int week = date.get(fields.weekOfWeekBasedYear());
        return String.format("%d-W%02d", year, week);
    }
}
