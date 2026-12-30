package cn.iocoder.yudao.module.ome.service.admin;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.biz.system.oauth2.OAuth2TokenCommonApi;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.common.util.servlet.ServletUtils;
import cn.iocoder.yudao.framework.security.core.service.SecurityFrameworkService;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.module.member.controller.admin.user.vo.MemberUserUpdateReqVO;
import cn.iocoder.yudao.module.member.dal.dataobject.user.MemberUserDO;
import cn.iocoder.yudao.module.member.dal.mysql.user.MemberUserMapper;
import cn.iocoder.yudao.module.member.service.user.MemberUserService;
import cn.iocoder.yudao.module.ome.controller.admin.ops.vo.OmeAdminDeviceUpdateReqVO;
import cn.iocoder.yudao.module.ome.controller.admin.ops.vo.OmeAdminRegisterReqVO;
import cn.iocoder.yudao.module.ome.controller.admin.ops.vo.OmeAdminSettingSaveReqVO;
import cn.iocoder.yudao.module.ome.controller.admin.ops.vo.OmeAdminUserUpdateReqVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.clarify.OmeClarificationDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceSettingDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceShadowDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeInstallCheckDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.fridge.OmeFridgeModelDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.guard.OmeAlertEventDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.home.OmeHomeDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.home.OmeHomeMemberDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.inventory.OmeInventoryBeliefDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.media.OmeMediaAssetDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.message.OmeMessageDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.observation.OmeObservationDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.ops.*;
import cn.iocoder.yudao.module.ome.dal.dataobject.order.OmeCouponDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.order.OmeOrderDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.order.OmeOrderItemDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.report.OmeReportDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.session.OmeFridgeSessionDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.setting.OmeUserSettingDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.commerce.OmePurchaseConfirmDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.commerce.OmeShoppingItemDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.commerce.OmeShoppingListDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.subscription.OmeEntitlementDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.subscription.OmeSubscriptionDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.subscription.OmeSubscriptionItemDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.voice.OmeVoiceInteractionDO;
import cn.iocoder.yudao.module.ome.dal.mysql.clarify.OmeClarificationMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.commerce.OmePurchaseConfirmMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.commerce.OmeShoppingItemMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.commerce.OmeShoppingListMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceSettingMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceShadowMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeInstallCheckMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.fridge.OmeFridgeModelMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.guard.OmeAlertEventMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.home.OmeHomeMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.home.OmeHomeMemberMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.inventory.OmeInventoryBeliefMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.media.OmeMediaAssetMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.message.OmeMessageMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.observation.OmeObservationMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.ops.*;
import cn.iocoder.yudao.module.ome.dal.mysql.order.OmeCouponMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.order.OmeOrderItemMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.order.OmeOrderMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.report.OmeReportMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.session.OmeFridgeSessionMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.setting.OmeUserSettingMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.subscription.OmeEntitlementMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.subscription.OmeSubscriptionItemMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.subscription.OmeSubscriptionMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.voice.OmeVoiceInteractionMapper;
import cn.iocoder.yudao.module.ome.enums.OmeAdminPermissions;
import cn.iocoder.yudao.module.ome.enums.OmeDeviceSettingCategoryEnum;
import cn.iocoder.yudao.module.ome.enums.OmeSessionStatusEnum;
import cn.iocoder.yudao.module.ome.framework.config.OmeProperties;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceDisplayUtils;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceShadowService;
import cn.iocoder.yudao.module.ome.service.device.OmeDeviceReleaseService;
import cn.iocoder.yudao.module.ome.service.guard.OmeAlertService;
import cn.iocoder.yudao.module.ome.service.subscription.SubscriptionPlanCatalog;
import cn.iocoder.yudao.module.system.controller.admin.auth.vo.AuthLoginRespVO;
import cn.iocoder.yudao.module.system.controller.admin.auth.vo.AuthRegisterReqVO;
import cn.iocoder.yudao.module.system.dal.dataobject.permission.RoleDO;
import cn.iocoder.yudao.module.system.dal.dataobject.social.SocialUserBindDO;
import cn.iocoder.yudao.module.system.dal.dataobject.user.AdminUserDO;
import cn.iocoder.yudao.module.system.dal.mysql.social.SocialUserBindMapper;
import cn.iocoder.yudao.module.system.dal.mysql.user.AdminUserMapper;
import cn.iocoder.yudao.module.system.service.auth.AdminAuthService;
import cn.iocoder.yudao.module.system.service.permission.PermissionService;
import cn.iocoder.yudao.module.system.service.permission.RoleService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertList;
import static cn.iocoder.yudao.module.member.enums.ErrorCodeConstants.USER_NOT_EXISTS;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.*;

@Service
@Validated
public class OmeAdminServiceImpl implements OmeAdminService {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter DAY_FMT = DateTimeFormatter.ofPattern("MM-dd");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** 设备功能设置字段展示顺序与文案，顺序与小程序「设备设置」页一致 */
    private static final Map<String, String> DEVICE_SETTING_FIELD_LABELS = createDeviceSettingFieldLabels();

    private static Map<String, String> createDeviceSettingFieldLabels() {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("imageConsent", "开关门时识别食材");
        labels.put("broadcast", "播报模式");
        labels.put("speakerVolume", "喇叭音量");
        labels.put("nightMute", "夜间静音");
        labels.put("alertDoor", "忘关门提醒");
        labels.put("alertPower", "停电提醒");
        labels.put("voiceConsent", "语音上云解析");
        labels.put("roommateAck", "查看同住人告知");
        return Collections.unmodifiableMap(labels);
    }

    @Resource private OmeHomeMapper homeMapper;
    @Resource private OmeHomeMemberMapper homeMemberMapper;
    @Resource private OmeDeviceMapper deviceMapper;
    @Resource private OmeDeviceShadowMapper shadowMapper;
    @Resource private OmeDeviceReleaseService deviceReleaseService;
    @Resource private OmeDeviceSettingMapper deviceSettingMapper;
    @Resource private OmeInstallCheckMapper installCheckMapper;
    @Resource private OmeAlertEventMapper alertEventMapper;
    @Resource private OmeFridgeSessionMapper sessionMapper;
    @Resource private OmeObservationMapper observationMapper;
    @Resource private OmeClarificationMapper clarificationMapper;
    @Resource private OmeInventoryBeliefMapper beliefMapper;
    @Resource private OmeVoiceInteractionMapper voiceMapper;
    @Resource private OmeOrderMapper orderMapper;
    @Resource private OmeSubscriptionMapper subscriptionMapper;
    @Resource private OmeSubscriptionItemMapper subscriptionItemMapper;
    @Resource private OmeCorrectionMapper correctionMapper;
    @Resource private OmeCloudQuotaMapper quotaMapper;
    @Resource private OmeFirmwareMapper firmwareMapper;
    @Resource private OmeTicketMapper ticketMapper;
    @Resource private OmePrivacyAuditMapper privacyAuditMapper;
    @Resource private OmeOpsLogMapper opsLogMapper;
    @Resource private OmeOpsSettingService opsSettingService;
    @Resource private OmeAlertService alertService;
    @Resource private OmeProperties omeProperties;
    @Resource private OmePipelineJobMapper pipelineJobMapper;
    @Resource private OmePipelineDlqMapper pipelineDlqMapper;
    @Resource private OmePipelineStageMapper pipelineStageMapper;
    @Resource private OmeFridgeModelMapper fridgeModelMapper;
    @Resource private OmeOrderItemMapper orderItemMapper;
    @Resource private OmeEntitlementMapper entitlementMapper;
    @Resource private OmeMediaAssetMapper mediaAssetMapper;
    @Resource private OmeMessageMapper messageMapper;
    @Resource private OmeCouponMapper couponMapper;
    @Resource private OmeUserSettingMapper userSettingMapper;
    @Resource private OmeReportMapper reportMapper;
    @Resource private OmeShoppingListMapper shoppingListMapper;
    @Resource private OmeShoppingItemMapper shoppingItemMapper;
    @Resource private OmePurchaseConfirmMapper purchaseConfirmMapper;
    @Resource private MemberUserMapper memberUserMapper;
    @Resource private MemberUserService memberUserService;
    @Resource private SocialUserBindMapper socialUserBindMapper;
    @Resource private OAuth2TokenCommonApi oauth2TokenCommonApi;
    @Resource private AdminUserMapper adminUserMapper;
    @Resource private AdminAuthService adminAuthService;
    @Resource private OmeDeviceShadowService shadowService;
    @Resource private RoleService roleService;
    @Resource private PermissionService permissionService;
    @Resource private SecurityFrameworkService securityFrameworkService;

    @Override
    public Map<String, Object> getSnapshot() {
        Map<String, Object> data = new LinkedHashMap<>();
        // 按当前账号权限裁剪快照，无权限的模块返回空数据，避免越权读取
        data.put("alertBadge", hasPerm(OmeAdminPermissions.ALERT_QUERY) ? openAlertCount() : 0);
        data.put("pendingBadge", hasPerm(OmeAdminPermissions.CLARIFICATION_QUERY)
                ? clarificationMapper.selectCount(new LambdaQueryWrapper<OmeClarificationDO>()
                        .eq(OmeClarificationDO::getStatus, "pending")) : 0);
        data.put("ticketBadge", hasPerm(OmeAdminPermissions.TICKET_QUERY) ? openTicketCount() : 0);
        data.put("sessionBadge", hasPerm(OmeAdminPermissions.SESSION_QUERY)
                ? sessionMapper.selectCount(new LambdaQueryWrapper<OmeFridgeSessionDO>().in(OmeFridgeSessionDO::getStatus,
                        "CAPTURING", "UPLOADING", "PROCESSING", "UPLOAD_TIMEOUT", "FAILED")) : 0);
        data.put("pipeline", hasPerm(OmeAdminPermissions.PIPELINE_QUERY) ? buildPipeline() : Map.of());
        data.put("settings", hasPerm(OmeAdminPermissions.SETTING_QUERY) ? getSettings() : Map.of());
        data.put("dashboard", hasPerm(OmeAdminPermissions.DASHBOARD_QUERY) ? getDashboard() : Map.of());
        return data;
    }

    private boolean hasPerm(String permission) {
        return securityFrameworkService.hasPermission(permission);
    }

    @Override
    public Map<String, Object> getDashboard() {

        LocalDate today = LocalDate.now();
        LocalDateTime dayStart = today.atStartOfDay();
        LocalDateTime dayEnd = today.plusDays(1).atStartOfDay();
        LocalDateTime monthStart = today.withDayOfMonth(1).atStartOfDay();
        LocalDateTime nextMonthStart = today.withDayOfMonth(1).plusMonths(1).atStartOfDay();

        Map<String, Object> deviceTotals = deviceMapper.dashboardTotals(
                LocalDateTime.now().minusSeconds(shadowService.heartbeatTimeoutSeconds() + 1L));

        Map<LocalDate, Long> eventsByDay = new LinkedHashMap<>();
        long silentEvents = 0;
        for (Map<String, Object> row : observationMapper.dailyCounts(today.minusDays(6).atStartOfDay(),
                dayEnd, omeProperties.getConfidence().getHigh())) {
            LocalDate day = LocalDate.parse(row.get("dayKey").toString());
            eventsByDay.put(day, ((Number) row.get("eventCount")).longValue());
            if (day.equals(today)) {
                silentEvents = ((Number) row.get("silentCount")).longValue();
            }
        }
        long todayEvents = eventsByDay.getOrDefault(today, 0L);
        String silentRate = todayEvents == 0 ? "0%" : Math.round(silentEvents * 100.0 / todayEvents) + "%";

        List<String> weekDays = new ArrayList<>();
        List<Long> weekBars = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            LocalDate day = today.minusDays(i);
            weekDays.add(day.format(DAY_FMT));
            weekBars.add(eventsByDay.getOrDefault(day, 0L));
        }

        long pendingCount = clarificationMapper.selectCount(new LambdaQueryWrapper<OmeClarificationDO>()
                .eq(OmeClarificationDO::getStatus, "pending"));
        long alertCount = openAlertCount();
        long openTickets = openTicketCount();
        long pendingCorrections = correctionMapper.selectCount(new LambdaQueryWrapper<OmeCorrectionDO>()
                .and(filter -> filter.isNull(OmeCorrectionDO::getUsedStatus).or().eq(OmeCorrectionDO::getUsedStatus, "pending")));

        Map<String, Object> quota = quotaMapper.dashboardTotals(OmeCloudQuotaMapper.currentPeriod(),
                omeProperties.getQuota().getRecogLimit(), omeProperties.getQuota().getAsrLimit(),
                omeProperties.getQuota().getRecipeLimit());
        BigDecimal avgCost = new BigDecimal(quota.get("avgCost").toString());
        long validSub = subscriptionMapper.selectCount(new LambdaQueryWrapper<OmeSubscriptionDO>()
                .and(filter -> filter.isNull(OmeSubscriptionDO::getStatus).or().ne(OmeSubscriptionDO::getStatus, "renew"))
                .and(filter -> filter.isNull(OmeSubscriptionDO::getEndTime).or()
                        .ge(OmeSubscriptionDO::getEndTime, today.plusDays(7).atStartOfDay())));
        Map<String, Object> monthly = orderMapper.selectMaps(new QueryWrapper<OmeOrderDO>()
                .select("COUNT(*) AS amount", "COALESCE(SUM(commission), 0) AS commission")
                .ge("create_time", monthStart).lt("create_time", nextMonthStart)).get(0);
        BigDecimal commission = new BigDecimal(monthly.get("commission").toString());

        long todaySessions = sessionMapper.selectCount(sessionWindow(dayStart, dayEnd));
        long abnormalSessions = sessionMapper.selectCount(sessionWindow(dayStart, dayEnd)
                .in(OmeFridgeSessionDO::getStatus, OmeSessionStatusEnum.FAILED.getStatus(),
                        OmeSessionStatusEnum.UPLOAD_TIMEOUT.getStatus()));
        long todayVoices = voiceMapper.selectCount(new LambdaQueryWrapper<OmeVoiceInteractionDO>()
                .ge(OmeVoiceInteractionDO::getCreateTime, dayStart).lt(OmeVoiceInteractionDO::getCreateTime, dayEnd));

        long quotaRecog = ((Number) quota.get("recog")).longValue();
        long quotaAsr = ((Number) quota.get("asr")).longValue();
        long quotaRecipe = ((Number) quota.get("recipe")).longValue();
        long quotaUsed = quotaRecog + quotaAsr + quotaRecipe;
        long quotaLimit = ((Number) quota.get("totalLimit")).longValue();
        long quotaUsagePct = quotaLimit == 0 ? 0L : Math.round(quotaUsed * 100.0 / quotaLimit);

        Map<String, Object> dashboard = new LinkedHashMap<>();
        dashboard.putAll(deviceTotals);
        dashboard.put("todayEvents", todayEvents);
        dashboard.put("silentEvents", silentEvents);
        dashboard.put("silentRate", silentRate);
        dashboard.put("pending", pendingCount);
        dashboard.put("alerts", alertCount);
        dashboard.put("avgCost", avgCost.setScale(1, RoundingMode.HALF_UP));
        dashboard.put("costTarget", omeProperties.getQuota().getCostTarget());
        dashboard.put("costLimit", omeProperties.getQuota().getCostLimit());
        dashboard.put("validSubscriptions", validSub);
        dashboard.put("commission", commission.setScale(1, RoundingMode.HALF_UP));
        dashboard.put("monthOrders", monthly.get("amount"));
        dashboard.put("openTickets", openTickets);
        dashboard.put("pendingCorrections", pendingCorrections);
        dashboard.put("todaySessions", todaySessions);
        dashboard.put("abnormalSessions", abnormalSessions);
        dashboard.put("totalSessions", sessionMapper.selectCount());
        dashboard.put("todayVoices", todayVoices);
        dashboard.put("totalVoices", voiceMapper.selectCount());
        dashboard.put("pipelineQueue", pipelineJobMapper.selectCount(new LambdaQueryWrapper<OmePipelineJobDO>()
                .in(OmePipelineJobDO::getStatus, "queued", "processing")));
        dashboard.put("model", latestVisionModel());
        dashboard.put("quotaUsagePct", quotaUsagePct);
        dashboard.put("quotaRecog", quotaRecog);
        dashboard.put("quotaAsr", quotaAsr);
        dashboard.put("quotaRecipe", quotaRecipe);
        List<Map<String, Object>> todo = new ArrayList<>();
        List<OmeAlertEventDO> recent = alertEventMapper.selectList(openAlerts()
                .orderByAsc(OmeAlertEventDO::getAlertNo, OmeAlertEventDO::getId).last("LIMIT 4"));
        List<Long> deviceIds = recent.stream().map(OmeAlertEventDO::getDeviceId).filter(Objects::nonNull).distinct().toList();
        Map<Long, OmeDeviceDO> devices = deviceIds.isEmpty() ? new HashMap<>() : deviceMapper.selectByIds(deviceIds)
                .stream().collect(Collectors.toMap(OmeDeviceDO::getId, Function.identity()));
        for (OmeAlertEventDO alert : recent) {
            OmeDeviceDO device = devices.get(alert.getDeviceId());
            todo.add(Map.of("device", device == null ? "" : StrUtil.blankToDefault(device.getSn(), String.valueOf(device.getId())),
                    "type", displayAlertType(alert.getType()), "level", displayAlertLevel(alert.getSeverity())));
        }
        dashboard.put("todoAlerts", todo);
        dashboard.put("weekDays", weekDays);
        dashboard.put("weekBars", weekBars);
        dashboard.put("updatedAt", LocalDateTime.now().format(TIME_FMT));
        return dashboard;
    }

    private LambdaQueryWrapper<OmeAlertEventDO> openAlerts() {
        return new LambdaQueryWrapper<OmeAlertEventDO>().and(query -> query.isNull(OmeAlertEventDO::getStatus)
                .or().notIn(OmeAlertEventDO::getStatus, "closed", "已关闭"));
    }

    private long openAlertCount() {
        return alertEventMapper.selectCount(openAlerts());
    }

    private long openTicketCount() {
        return ticketMapper.selectCount(new LambdaQueryWrapper<OmeTicketDO>().and(query -> query.isNull(OmeTicketDO::getStatus)
                .or().notIn(OmeTicketDO::getStatus, "done", "已完成")));
    }

    private LocalDateTime sessionTime(OmeFridgeSessionDO session) {
        return session.getOpenedAt() != null ? session.getOpenedAt() : session.getCreateTime();
    }

    private LambdaQueryWrapper<OmeFridgeSessionDO> sessionWindow(LocalDateTime start, LocalDateTime end) {
        return new LambdaQueryWrapper<OmeFridgeSessionDO>()
                .and(query -> query.ge(OmeFridgeSessionDO::getOpenedAt, start).lt(OmeFridgeSessionDO::getOpenedAt, end)
                        .or(fallback -> fallback.isNull(OmeFridgeSessionDO::getOpenedAt)
                                .ge(OmeFridgeSessionDO::getCreateTime, start).lt(OmeFridgeSessionDO::getCreateTime, end)));
    }

    private String latestVisionModel() {
        OmeObservationDO observation = observationMapper.selectOne(new LambdaQueryWrapper<OmeObservationDO>()
                .select(OmeObservationDO::getModelVersion, OmeObservationDO::getCreateTime)
                .isNotNull(OmeObservationDO::getCreateTime)
                .apply("TRIM(model_version) <> ''")
                .orderByDesc(OmeObservationDO::getCreateTime, OmeObservationDO::getId).last("LIMIT 1"));
        String model = observation == null ? null : observation.getModelVersion();
        LocalDateTime latest = observation == null ? null : observation.getCreateTime();
        OmeFridgeSessionDO session = sessionMapper.selectOne(new LambdaQueryWrapper<OmeFridgeSessionDO>()
                .select(OmeFridgeSessionDO::getOpenedAt, OmeFridgeSessionDO::getCreateTime, OmeFridgeSessionDO::getModelVersion)
                .apply("TRIM(model_version) <> ''")
                .last("ORDER BY COALESCE(opened_at, create_time) DESC, id DESC LIMIT 1"));
        if (session != null && (latest == null || sessionTime(session) != null && sessionTime(session).isAfter(latest))) {
            model = session.getModelVersion();
        }
        return model == null ? "—" : model;
    }

    @Override
    public Map<String, Object> getSettings() {
        OmeOpsSettingDO setting = opsSettingService.getSetting();
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("doorAlert", Boolean.TRUE.equals(setting.getDoorAlert()));
        map.put("powerAlert", Boolean.TRUE.equals(setting.getPowerAlert()));
        map.put("nightQuiet", Boolean.TRUE.equals(setting.getNightQuiet()));
        map.put("clipDelete", Boolean.TRUE.equals(setting.getClipDelete()));
        // 置信度分层与云服务默认配额直接来源于后端生效配置，避免运营台文案与实际策略不一致
        map.put("confidenceHigh", omeProperties.getConfidence().getHigh());
        map.put("confidenceMid", omeProperties.getConfidence().getMid());
        Map<String, Object> quota = new LinkedHashMap<>();
        quota.put("recogLimit", omeProperties.getQuota().getRecogLimit());
        quota.put("asrLimit", omeProperties.getQuota().getAsrLimit());
        quota.put("recipeLimit", omeProperties.getQuota().getRecipeLimit());
        quota.put("costTarget", omeProperties.getQuota().getCostTarget());
        quota.put("costLimit", omeProperties.getQuota().getCostLimit());
        map.put("quota", quota);
        return map;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateSetting(OmeAdminSettingSaveReqVO reqVO) {
        boolean enabled = reqVO.getEnabled() != null ? reqVO.getEnabled()
                : !opsSettingService.getSettingValue(reqVO.getKey());
        opsSettingService.updateSetting(reqVO.getKey(), enabled);
        addLog("更新系统设置", reqVO.getKey() + (enabled ? " 开启" : " 关闭"));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AuthLoginRespVO register(OmeAdminRegisterReqVO reqVO) {
        if (adminUserMapper.selectByUsername(reqVO.getUsername()) != null) {
            throw new IllegalArgumentException("该账号已存在");
        }
        if (StrUtil.isNotBlank(reqVO.getPhone()) && adminUserMapper.selectByMobile(reqVO.getPhone()) != null) {
            throw new IllegalArgumentException("该手机号已注册");
        }
        AuthRegisterReqVO registerReqVO = new AuthRegisterReqVO();
        registerReqVO.setUsername(reqVO.getUsername());
        registerReqVO.setNickname(reqVO.getName());
        registerReqVO.setPassword(reqVO.getPassword());
        AuthLoginRespVO respVO = adminAuthService.register(registerReqVO);
        AdminUserDO user = adminUserMapper.selectByUsername(reqVO.getUsername());
        if (user != null) {
            AdminUserDO update = new AdminUserDO();
            update.setId(user.getId());
            if (StrUtil.isNotBlank(reqVO.getPhone())) {
                update.setMobile(reqVO.getPhone());
            }
            update.setRemark(StrUtil.blankToDefault(reqVO.getRole(), "客服"));
            adminUserMapper.updateById(update);
            // 自助注册默认授予只读客服角色，更高权限由超级管理员在运营账号中分配
            RoleDO defaultRole = findRoleByCode(OmeAdminPermissions.ROLE_SUPPORT);
            if (defaultRole != null) {
                permissionService.assignUserRole(user.getId(), Collections.singleton(defaultRole.getId()));
            }
        }
        addLog("注册运营账号", reqVO.getUsername() + "（默认角色：客服）");
        return respVO;
    }

    private RoleDO findRoleByCode(String code) {
        return roleService.getRoleList().stream()
                .filter(role -> code.equals(role.getCode()))
                .filter(role -> CommonStatusEnum.ENABLE.getStatus().equals(role.getStatus()))
                .findFirst().orElse(null);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void closeAlert(String id) {
        OmeAlertEventDO alert = findAlert(id);
        OmeAlertEventDO update = new OmeAlertEventDO();
        update.setId(alert.getId());
        update.setStatus("closed");
        update.setClosedAt(LocalDateTime.now());
        update.setClosedBy(SecurityFrameworkUtils.getLoginUserId());
        alertEventMapper.updateById(update);
        addLog("处理设备告警", StrUtil.blankToDefault(alert.getAlertNo(), id));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void urgeClarification(String id) {
        OmeClarificationDO item = findClarification(id);
        OmeClarificationDO update = new OmeClarificationDO();
        update.setId(item.getId());
        update.setUrgeCount(item.getUrgeCount() == null ? 1 : item.getUrgeCount() + 1);
        update.setLastUrgedAt(LocalDateTime.now());
        update.setLastUrgedBy(SecurityFrameworkUtils.getLoginUserId());
        clarificationMapper.updateById(update);
        addLog("催办待确认", "PD-" + item.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void reviewCorrection(String id) {
        OmeCorrectionDO item = correctionMapper.selectByCorrectionNo(id);
        if (item == null && StrUtil.isNumeric(id)) {
            item = correctionMapper.selectById(Long.valueOf(id));
        }
        if (item == null) {
            throw exception(CORRECTION_NOT_EXISTS);
        }
        OmeCorrectionDO update = new OmeCorrectionDO();
        update.setId(item.getId());
        update.setUsedStatus("adopted");
        update.setAuditedBy(SecurityFrameworkUtils.getLoginUserId());
        update.setAuditedAt(LocalDateTime.now());
        correctionMapper.updateById(update);
        addLog("审核纠错回流", item.getCorrectionNo());
    }

    @Override
    public void remindSubscription(String id) {
        OmeSubscriptionDO item = findSubscription(id);
        addLog("发送续费提醒", "SUB-" + item.getId());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void verifyOrder(String id) {
        OmeOrderDO order = findOrder(id);
        if (!"pending_arrival".equals(order.getVerifyStatus())) {
            throw new IllegalArgumentException("当前订单无需核销");
        }
        OmeOrderDO update = new OmeOrderDO();
        update.setId(order.getId());
        update.setVerifyStatus("verified");
        update.setStatus("done");
        update.setVerifiedAt(LocalDateTime.now());
        update.setVerifiedBy(SecurityFrameworkUtils.getLoginUserId());
        orderMapper.updateById(update);
        addLog("到货核销", order.getOrderNo());
    }

    @Override
    public void pushOta(String version) {
        OmeFirmwareDO firmware = firmwareMapper.selectByVersion(version);
        if (firmware == null) {
            throw exception(FIRMWARE_NOT_EXISTS);
        }
        addLog("推送固件", version);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void closeTicket(String id) {
        OmeTicketDO ticket = ticketMapper.selectByTicketNo(id);
        if (ticket == null && StrUtil.isNumeric(id)) {
            ticket = ticketMapper.selectById(Long.valueOf(id));
        }
        if (ticket == null) {
            throw exception(TICKET_NOT_EXISTS);
        }
        OmeTicketDO update = new OmeTicketDO();
        update.setId(ticket.getId());
        update.setStatus("done");
        update.setResolvedAt(LocalDateTime.now());
        update.setResolution(StrUtil.blankToDefault(ticket.getResolution(), "售后处理完成"));
        ticketMapper.updateById(update);
        addLog("完成售后工单", ticket.getTicketNo());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void retrySession(String id) {
        OmeFridgeSessionDO session = sessionMapper.selectBySessionNo(id);
        if (session == null && StrUtil.isNumeric(id)) {
            session = sessionMapper.selectById(Long.valueOf(id));
        }
        if (session == null) {
            throw exception(SESSION_NOT_EXISTS);
        }
        OmeFridgeSessionDO update = new OmeFridgeSessionDO();
        update.setId(session.getId());
        update.setStatus("PROCESSING");
        update.setMediaStatus("uploaded");
        update.setFailReason("");
        update.setModelVersion("vision-1.8.2");
        sessionMapper.updateById(update);
        addLog("补偿开门会话", session.getSessionNo());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void retryJob(String id) {
        OmePipelineJobDO job = pipelineJobMapper.selectByJobNo(id);
        if (job == null) {
            throw exception(PIPELINE_JOB_NOT_EXISTS);
        }
        OmePipelineJobDO update = new OmePipelineJobDO();
        update.setId(job.getId());
        update.setStatus("queued");
        update.setStage("wait_retry");
        update.setAttempts(job.getAttempts() == null ? 1 : job.getAttempts() + 1);
        update.setErrorCode(null);
        pipelineJobMapper.updateById(update);
        addLog("重试识别任务", job.getJobNo());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void requeueDlq(String id) {
        OmePipelineDlqDO dlq = pipelineDlqMapper.selectByDlqNo(id);
        if (dlq == null) {
            throw exception(PIPELINE_DLQ_NOT_EXISTS);
        }
        pipelineDlqMapper.deleteById(dlq.getId());
        OmePipelineJobDO job = OmePipelineJobDO.builder()
                .jobNo("JOB-" + System.currentTimeMillis() % 100000)
                .sessionId(dlq.getSessionId())
                .sessionNo(dlq.getSessionNo())
                .stage("wait_retry")
                .status("queued")
                .attempts(0)
                .build();
        pipelineJobMapper.insert(job);
        addLog("死信重新入队", dlq.getDlqNo());
    }

    @Override
    public void recheckInstall(String deviceSn) {
        OmeDeviceDO device = deviceMapper.selectBySn(deviceSn);
        if (device == null && StrUtil.isNumeric(deviceSn)) {
            device = deviceMapper.selectById(Long.valueOf(deviceSn));
        }
        if (device == null) {
            throw exception(DEVICE_NOT_EXISTS);
        }
        shadowService.getOrCreateShadow(device.getId());
        addLog("发起安装自检", device.getSn());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateDevice(Long deviceId, OmeAdminDeviceUpdateReqVO reqVO) {
        OmeDeviceDO device = deviceMapper.selectById(deviceId);
        if (device == null) {
            throw exception(DEVICE_NOT_EXISTS);
        }
        // 序列号全局唯一（仅约束未删除记录的 sn）
        if (StrUtil.isNotBlank(reqVO.getSn()) && !reqVO.getSn().equals(device.getSn())) {
            OmeDeviceDO existsSn = deviceMapper.selectBySn(reqVO.getSn());
            if (existsSn != null && !existsSn.getId().equals(deviceId)) {
                throw exception(DEVICE_SN_EXISTS);
            }
        }
        String oldSn = device.getSn();
        boolean snChanged = reqVO.getSn() != null && !reqVO.getSn().equals(oldSn);
        OmeDeviceDO update = new OmeDeviceDO();
        update.setId(device.getId());
        update.setName(reqVO.getName());
        if (reqVO.getSn() != null) {
            update.setSn(reqVO.getSn());
        }
        if (reqVO.getKind() != null) {
            update.setKind(reqVO.getKind());
        }
        if (reqVO.getRoom() != null) {
            update.setRoom(reqVO.getRoom());
        }
        if (reqVO.getFirmware() != null) {
            update.setFirmware(reqVO.getFirmware());
        }
        if (reqVO.getStatus() != null) {
            update.setStatus(reqVO.getStatus());
        }
        deviceMapper.updateById(update);
        if (snChanged) {
            deviceReleaseService.recordRelease(oldSn, "admin_change_sn");
        }
        boolean releasedStatus = "unbound".equals(reqVO.getStatus()) || "revoked".equals(reqVO.getStatus());
        if (releasedStatus) {
            deviceReleaseService.recordRelease(reqVO.getSn() != null ? reqVO.getSn() : oldSn, "admin_status");
        }
        if (StrUtil.isNotBlank(reqVO.getSn()) && !releasedStatus) {
            deviceReleaseService.clearRelease(reqVO.getSn());
        }
        // 运营将设备置为已解绑时同样清空家庭归属并记录解绑时间
        if ("unbound".equals(reqVO.getStatus()) && device.getHomeId() != null) {
            deviceMapper.update(null, new LambdaUpdateWrapper<OmeDeviceDO>()
                    .eq(OmeDeviceDO::getId, deviceId)
                    .set(OmeDeviceDO::getHomeId, null)
                    .set(OmeDeviceDO::getUserId, null)
                    .set(OmeDeviceDO::getHomeDisplay, false)
                    .set(OmeDeviceDO::getUnbindAt, LocalDateTime.now()));
        }
        addLog("修改设备", StrUtil.blankToDefault(reqVO.getSn(), String.valueOf(device.getId())));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteDevice(Long deviceId) {
        OmeDeviceDO device = deviceMapper.selectById(deviceId);
        if (device == null) {
            throw exception(DEVICE_NOT_EXISTS);
        }
        String detail = StrUtil.blankToDefault(device.getSn(), String.valueOf(device.getId()));
        OmeDeviceShadowDO shadow = shadowMapper.selectByDeviceId(deviceId);
        if (shadow != null) {
            shadowMapper.deleteById(shadow.getId());
        }
        OmeDeviceSettingDO setting = deviceSettingMapper.selectByDeviceId(deviceId);
        if (setting != null) {
            deviceSettingMapper.deleteById(setting.getId());
        }
        // 订阅按设备归属，删除设备时一并清理该设备的订阅与订阅项目
        List<OmeSubscriptionDO> deviceSubscriptions = subscriptionMapper.selectListByDeviceIds(Collections.singletonList(deviceId));
        if (CollUtil.isNotEmpty(deviceSubscriptions)) {
            subscriptionItemMapper.delete(new LambdaQueryWrapper<OmeSubscriptionItemDO>()
                    .in(OmeSubscriptionItemDO::getSubscriptionId, convertList(deviceSubscriptions, OmeSubscriptionDO::getId)));
            subscriptionMapper.delete(new LambdaQueryWrapper<OmeSubscriptionDO>()
                    .in(OmeSubscriptionDO::getId, convertList(deviceSubscriptions, OmeSubscriptionDO::getId)));
        }
        deviceMapper.deleteById(deviceId);
        deviceReleaseService.recordRelease(device.getSn(), "admin_delete_device");
        addLog("删除设备", detail);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateUser(Long userId, OmeAdminUserUpdateReqVO reqVO) {
        MemberUserDO user = memberUserMapper.selectById(userId);
        if (user == null) {
            throw exception(USER_NOT_EXISTS);
        }
        if (reqVO.getStatus() == null || (reqVO.getStatus() != 0 && reqVO.getStatus() != 1)) {
            throw new IllegalArgumentException("用户状态不合法");
        }
        MemberUserUpdateReqVO updateReqVO = new MemberUserUpdateReqVO();
        updateReqVO.setId(userId);
        updateReqVO.setMobile(reqVO.getMobile());
        updateReqVO.setStatus(reqVO.getStatus().byteValue());
        updateReqVO.setNickname(StrUtil.nullToEmpty(reqVO.getNickname()));
        updateReqVO.setName(StrUtil.nullToEmpty(reqVO.getName()));
        updateReqVO.setEmail(StrUtil.nullToEmpty(reqVO.getEmail()));
        updateReqVO.setMark(StrUtil.nullToEmpty(reqVO.getMark()));
        updateReqVO.setSex(reqVO.getSex());
        updateReqVO.setBirthday(reqVO.getBirthday() == null ? null : reqVO.getBirthday().atStartOfDay());
        memberUserService.updateUser(updateReqVO);
        addLog("修改用户", displayName(user));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteUser(Long userId) {
        MemberUserDO user = memberUserMapper.selectById(userId);
        if (user == null) {
            throw exception(USER_NOT_EXISTS);
        }
        // 1. 移除该用户在所有家庭中的成员关系，避免残留无效成员
        homeMemberMapper.deleteByUserId(userId);
        // 2. 处理其作为户主的家庭：有其他成员则转移户主，否则级联清理家庭、设备与业务数据
        List<OmeHomeDO> ownedHomes = homeMapper.selectList(new LambdaQueryWrapper<OmeHomeDO>()
                .eq(OmeHomeDO::getOwnerUserId, userId));
        for (OmeHomeDO home : ownedHomes) {
            List<OmeHomeMemberDO> remaining = homeMemberMapper.selectListByHomeId(home.getId());
            if (CollUtil.isNotEmpty(remaining)) {
                OmeHomeMemberDO nextOwner = remaining.get(0);
                homeMapper.updateById(OmeHomeDO.builder().id(home.getId())
                        .ownerUserId(nextOwner.getUserId()).build());
                homeMemberMapper.update(null, new LambdaUpdateWrapper<OmeHomeMemberDO>()
                        .eq(OmeHomeMemberDO::getId, nextOwner.getId())
                        .set(OmeHomeMemberDO::getRole, "owner"));
                // 家庭仍存在时，设备账号归属转移给新户主；订阅属于购买账号，不随户主转移
                deviceMapper.update(null, new LambdaUpdateWrapper<OmeDeviceDO>()
                        .eq(OmeDeviceDO::getHomeId, home.getId())
                        .set(OmeDeviceDO::getUserId, nextOwner.getUserId()));
            } else {
                deleteHomeCascade(home.getId());
            }
        }
        // 3. 清理与用户个人绑定的数据
        List<OmeSubscriptionDO> userSubscriptions = subscriptionMapper.selectListByUserId(userId);
        if (CollUtil.isNotEmpty(userSubscriptions)) {
            subscriptionItemMapper.delete(new LambdaQueryWrapper<OmeSubscriptionItemDO>()
                    .in(OmeSubscriptionItemDO::getSubscriptionId, convertList(userSubscriptions, OmeSubscriptionDO::getId)));
            subscriptionMapper.delete(new LambdaQueryWrapper<OmeSubscriptionDO>()
                    .eq(OmeSubscriptionDO::getUserId, userId));
        }
        messageMapper.delete(new LambdaQueryWrapper<OmeMessageDO>().eq(OmeMessageDO::getUserId, userId));
        purchaseConfirmMapper.delete(new LambdaQueryWrapper<OmePurchaseConfirmDO>().eq(OmePurchaseConfirmDO::getUserId, userId));
        ticketMapper.delete(new LambdaQueryWrapper<OmeTicketDO>().eq(OmeTicketDO::getUserId, userId));
        correctionMapper.delete(new LambdaQueryWrapper<OmeCorrectionDO>().eq(OmeCorrectionDO::getUserId, userId));
        voiceMapper.delete(new LambdaQueryWrapper<OmeVoiceInteractionDO>().eq(OmeVoiceInteractionDO::getUserId, userId));
        couponMapper.delete(new LambdaQueryWrapper<OmeCouponDO>().eq(OmeCouponDO::getUserId, userId));
        userSettingMapper.delete(new LambdaQueryWrapper<OmeUserSettingDO>().eq(OmeUserSettingDO::getUserId, userId));
        List<OmeOrderDO> userOrders = orderMapper.selectList(new LambdaQueryWrapper<OmeOrderDO>()
                .eq(OmeOrderDO::getUserId, userId));
        if (CollUtil.isNotEmpty(userOrders)) {
            List<Long> orderIds = convertList(userOrders, OmeOrderDO::getId);
            orderItemMapper.delete(new LambdaQueryWrapper<OmeOrderItemDO>().in(OmeOrderItemDO::getOrderId, orderIds));
            orderMapper.delete(new LambdaQueryWrapper<OmeOrderDO>().in(OmeOrderDO::getId, orderIds));
        }
        // 4. 清理会员的微信/社交绑定和登录令牌，避免残留绑定指向已删除的用户
        List<SocialUserBindDO> socialBinds = socialUserBindMapper.selectListByUserIdAndUserType(
                userId, UserTypeEnum.MEMBER.getValue());
        for (SocialUserBindDO bind : socialBinds) {
            socialUserBindMapper.deleteByUserTypeAndSocialUserId(
                    UserTypeEnum.MEMBER.getValue(), bind.getSocialUserId());
        }
        oauth2TokenCommonApi.removeAccessToken(userId, UserTypeEnum.MEMBER.getValue());
        // 5. 最后删除会员本身
        memberUserMapper.deleteById(userId);
        addLog("删除用户", displayName(user));
    }

    /**
     * 级联清理家庭：设备解绑保留硬件档案，家庭下会话/识别/库存/告警/订阅等家庭空间数据一并删除；
     * 订单、工单、纠错、语音、消息等账号级数据改按 user_id / device_id 归属清理
     */
    private void deleteHomeCascade(Long homeId) {
        OmeHomeDO home = homeMapper.selectById(homeId);
        Long ownerUserId = home == null ? null : home.getOwnerUserId();
        List<OmeDeviceDO> devices = deviceMapper.selectList(new LambdaQueryWrapper<OmeDeviceDO>()
                .eq(OmeDeviceDO::getHomeId, homeId));
        List<Long> deviceIds = convertList(devices, OmeDeviceDO::getId);
        List<OmeFridgeSessionDO> sessions = sessionMapper.selectList(new LambdaQueryWrapper<OmeFridgeSessionDO>()
                .eq(OmeFridgeSessionDO::getHomeId, homeId));
        List<Long> sessionIds = convertList(sessions, OmeFridgeSessionDO::getId);
        // 观测/待确认已改为通过会话、信念与设备派生家庭归属
        List<OmeObservationDO> observations = CollUtil.isEmpty(sessionIds) ? Collections.emptyList()
                : observationMapper.selectList(new LambdaQueryWrapper<OmeObservationDO>()
                        .in(OmeObservationDO::getSessionId, sessionIds));
        List<Long> observationIds = convertList(observations, OmeObservationDO::getId);
        List<OmeInventoryBeliefDO> beliefs = beliefMapper.selectList(new LambdaQueryWrapper<OmeInventoryBeliefDO>()
                .eq(OmeInventoryBeliefDO::getHomeId, homeId));
        List<Long> beliefIds = convertList(beliefs, OmeInventoryBeliefDO::getId);
        if (CollUtil.isNotEmpty(sessionIds)) {
            mediaAssetMapper.delete(new LambdaQueryWrapper<OmeMediaAssetDO>()
                    .in(OmeMediaAssetDO::getSessionId, sessionIds));
            pipelineJobMapper.delete(new LambdaQueryWrapper<OmePipelineJobDO>()
                    .in(OmePipelineJobDO::getSessionId, sessionIds));
            pipelineDlqMapper.delete(new LambdaQueryWrapper<OmePipelineDlqDO>()
                    .in(OmePipelineDlqDO::getSessionId, sessionIds));
        }
        sessionMapper.delete(new LambdaQueryWrapper<OmeFridgeSessionDO>().eq(OmeFridgeSessionDO::getHomeId, homeId));
        if (CollUtil.isNotEmpty(sessionIds)) {
            observationMapper.delete(new LambdaQueryWrapper<OmeObservationDO>().in(OmeObservationDO::getSessionId, sessionIds));
            clarificationMapper.delete(new LambdaQueryWrapper<OmeClarificationDO>().in(OmeClarificationDO::getSessionId, sessionIds));
        }
        beliefMapper.delete(new LambdaQueryWrapper<OmeInventoryBeliefDO>().eq(OmeInventoryBeliefDO::getHomeId, homeId));
        if (CollUtil.isNotEmpty(deviceIds)) {
            clarificationMapper.delete(new LambdaQueryWrapper<OmeClarificationDO>().in(OmeClarificationDO::getDeviceId, deviceIds));
        }
        if (CollUtil.isNotEmpty(beliefIds)) {
            clarificationMapper.delete(new LambdaQueryWrapper<OmeClarificationDO>().in(OmeClarificationDO::getBeliefId, beliefIds));
        }
        alertEventMapper.delete(new LambdaQueryWrapper<OmeAlertEventDO>().eq(OmeAlertEventDO::getHomeId, homeId));
        reportMapper.delete(new LambdaQueryWrapper<OmeReportDO>().eq(OmeReportDO::getHomeId, homeId));
        // 语音/工单/消息已改为按账号或设备归属，按设备与户主清理
        if (CollUtil.isNotEmpty(deviceIds)) {
            voiceMapper.delete(new LambdaQueryWrapper<OmeVoiceInteractionDO>()
                    .in(OmeVoiceInteractionDO::getDeviceId, deviceIds));
            ticketMapper.delete(new LambdaQueryWrapper<OmeTicketDO>()
                    .in(OmeTicketDO::getDeviceId, deviceIds));
            messageMapper.delete(new LambdaQueryWrapper<OmeMessageDO>()
                    .in(OmeMessageDO::getDeviceId, deviceIds));
        }
        if (ownerUserId != null) {
            voiceMapper.delete(new LambdaQueryWrapper<OmeVoiceInteractionDO>().eq(OmeVoiceInteractionDO::getUserId, ownerUserId));
            ticketMapper.delete(new LambdaQueryWrapper<OmeTicketDO>().eq(OmeTicketDO::getUserId, ownerUserId));
            correctionMapper.delete(new LambdaQueryWrapper<OmeCorrectionDO>().eq(OmeCorrectionDO::getUserId, ownerUserId));
        }
        // 纠错记录可能由其他家庭成员提交，按关联观测/信念一并清理
        if (CollUtil.isNotEmpty(observationIds)) {
            correctionMapper.delete(new LambdaQueryWrapper<OmeCorrectionDO>()
                    .in(OmeCorrectionDO::getObservationId, observationIds));
        }
        if (CollUtil.isNotEmpty(beliefIds)) {
            correctionMapper.delete(new LambdaQueryWrapper<OmeCorrectionDO>()
                    .in(OmeCorrectionDO::getBeliefId, beliefIds));
        }
        purchaseConfirmMapper.delete(new LambdaQueryWrapper<OmePurchaseConfirmDO>().eq(OmePurchaseConfirmDO::getHomeId, homeId));
        List<OmeShoppingListDO> lists = shoppingListMapper.selectList(new LambdaQueryWrapper<OmeShoppingListDO>()
                .eq(OmeShoppingListDO::getHomeId, homeId));
        if (CollUtil.isNotEmpty(lists)) {
            List<Long> listIds = convertList(lists, OmeShoppingListDO::getId);
            shoppingItemMapper.delete(new LambdaQueryWrapper<OmeShoppingItemDO>()
                    .in(OmeShoppingItemDO::getListId, listIds));
            shoppingListMapper.delete(new LambdaQueryWrapper<OmeShoppingListDO>().eq(OmeShoppingListDO::getHomeId, homeId));
        }
        // 订单与订阅改为账号级数据：删除用户时已按 user_id 清理，这里不再按家庭删除
        entitlementMapper.delete(new LambdaQueryWrapper<OmeEntitlementDO>().eq(OmeEntitlementDO::getHomeId, homeId));
        quotaMapper.delete(new LambdaQueryWrapper<OmeCloudQuotaDO>().eq(OmeCloudQuotaDO::getHomeId, homeId));
        // 设备不物理删除，解绑后保留硬件档案供重新分配（包含 revoked 等非 bound 状态设备）
        for (OmeDeviceDO device : devices) {
            deviceReleaseService.recordRelease(device.getSn(), "admin_delete_user");
            deviceMapper.update(null, new LambdaUpdateWrapper<OmeDeviceDO>()
                    .eq(OmeDeviceDO::getId, device.getId())
                    .set(OmeDeviceDO::getHomeId, null)
                    .set(OmeDeviceDO::getUserId, null)
                    .set(OmeDeviceDO::getStatus, "unbound")
                    .set(OmeDeviceDO::getHomeDisplay, false)
                    .set(OmeDeviceDO::getUnbindAt, LocalDateTime.now()));
            shadowService.markOffline(device.getId());
        }
        homeMemberMapper.deleteByHomeId(homeId);
        homeMapper.deleteById(homeId);
    }

    @Override
    public Map<String, Object> getDevicesPage(int pageNo, int pageSize, Map<String, String> query) {
        return devicePage(pageNo, pageSize, query, false);
    }

    @Override
    public Map<String, Object> getShadowsPage(int pageNo, int pageSize, Map<String, String> query) {
        return devicePage(pageNo, pageSize, query, true);
    }

    private Map<String, Object> devicePage(int pageNo, int pageSize, Map<String, String> query, boolean shadowsOnly) {
        Page<OmeDeviceDO> page = adminPage(pageNo, pageSize);
        Context ctx = new Context();
        ctx.devices = deviceMapper.adminPage(page, cleanFilters(query),
                LocalDateTime.now().minusSeconds(shadowService.heartbeatTimeoutSeconds() + 1L), shadowsOnly);
        if (ctx.devices.isEmpty()) {
            return shadowsOnly ? Map.of("list", List.of(), "total", page.getTotal())
                    : Map.of("list", List.of(), "shadows", List.of(), "total", page.getTotal());
        }
        List<Long> ids = convertList(ctx.devices, OmeDeviceDO::getId);
        List<Long> homes = ctx.devices.stream().map(OmeDeviceDO::getHomeId).filter(Objects::nonNull).distinct().toList();
        ctx.homeMap = homes.isEmpty() ? new HashMap<>() : homeMapper.selectByIds(homes).stream()
                .collect(Collectors.toMap(OmeHomeDO::getId, Function.identity()));
        Set<Long> accounts = ctx.homeMap.values().stream().map(OmeHomeDO::getOwnerUserId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (!shadowsOnly) {
            ctx.devices.stream().map(OmeDeviceDO::getUserId).filter(Objects::nonNull).forEach(accounts::add);
        }
        ctx.userMap = accounts.isEmpty() ? new HashMap<>() : memberUserMapper.selectByIds(accounts).stream()
                .collect(Collectors.toMap(MemberUserDO::getId, Function.identity()));
        ctx.shadows = shadowMapper.selectList(new LambdaQueryWrapper<OmeDeviceShadowDO>()
                .in(OmeDeviceShadowDO::getDeviceId, ids));
        ctx.shadowMap = ctx.shadows.stream()
                .collect(Collectors.toMap(OmeDeviceShadowDO::getDeviceId, Function.identity(), (first, next) -> first));
        if (shadowsOnly) {
            return Map.of("list", buildShadows(ctx), "total", page.getTotal());
        }
        ctx.deviceSettingMap = deviceSettingMapper.selectList(new LambdaQueryWrapper<OmeDeviceSettingDO>()
                .in(OmeDeviceSettingDO::getDeviceId, ids)).stream()
                .collect(Collectors.toMap(OmeDeviceSettingDO::getDeviceId, Function.identity(), (first, next) -> first));
        for (OmeFridgeSessionDO latest : sessionMapper.latestOpenedByDevice(ids)) {
            ctx.latestByDevice.put(latest.getDeviceId(), latest);
        }
        List<Long> models = ctx.devices.stream().map(OmeDeviceDO::getModelId).filter(Objects::nonNull).distinct().toList();
        ctx.fridgeModelMap = models.isEmpty() ? new HashMap<>() : fridgeModelMapper.selectByIds(models).stream()
                .collect(Collectors.toMap(OmeFridgeModelDO::getId, Function.identity()));
        List<Map<String, Object>> shadows = hasPerm(OmeAdminPermissions.SHADOW_QUERY) ? buildShadows(ctx) : List.of();
        return Map.of("list", buildDevices(ctx), "shadows", shadows, "total", page.getTotal());
    }

    private List<Map<String, Object>> buildDevices(Context ctx) {
        Map<Long, Long> alertCount = new HashMap<>();
        for (Map<String, Object> row : alertEventMapper.selectMaps(new QueryWrapper<OmeAlertEventDO>()
                .select("device_id AS deviceKey", "COUNT(*) AS amount").in("device_id", convertList(ctx.devices, OmeDeviceDO::getId))
                .and(query -> query.isNull("status").or().notIn("status", "closed", "已关闭")).groupBy("device_id"))) {
            alertCount.put(((Number) row.get("deviceKey")).longValue(), ((Number) row.get("amount")).longValue());
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (OmeDeviceDO device : ctx.devices) {
            OmeHomeDO home = device.getHomeId() == null ? null : ctx.homeMap.get(device.getHomeId());
            Long accountUserId = accountUserId(ctx, device);
            MemberUserDO owner = accountUserId == null ? null : ctx.userMap.get(accountUserId);
            OmeDeviceShadowDO shadow = ctx.shadowMap.get(device.getId());
            OmeFridgeModelDO model = device.getModelId() == null ? null : ctx.fridgeModelMap.get(device.getModelId());
            OmeFridgeSessionDO latestSession = ctx.latestByDevice.get(device.getId());
            boolean online = shadowService.isOnline(device, shadow);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", StrUtil.blankToDefault(device.getSn(), String.valueOf(device.getId())));
            row.put("deviceId", device.getId());
            row.put("name", StrUtil.blankToDefault(device.getName(), ""));
            row.put("sn", StrUtil.blankToDefault(device.getSn(), ""));
            row.put("kind", StrUtil.blankToDefault(device.getKind(), "ome"));
            row.put("room", StrUtil.blankToDefault(device.getRoom(), ""));
            row.put("wifiSsid", StrUtil.blankToDefault(device.getWifiSsid(), ""));
            row.put("provisionStatus", StrUtil.blankToDefault(device.getProvisionStatus(), "unprovisioned"));
            row.put("user", StrUtil.blankToDefault(displayName(owner), "未绑定"));
            row.put("userId", accountUserId);
            row.put("city", home == null ? "" : StrUtil.blankToDefault(home.getCity(), ""));
            row.put("online", online);
            // 供电/网络/门状态均来自设备影子，型号名来自型号表，最近事件来自会话表
            row.put("power", OmeDeviceDisplayUtils.powerSource(shadow == null ? null : shadow.getPowerSource()));
            row.put("wifi", OmeDeviceDisplayUtils.wifi(shadow == null ? null : shadow.getWifiRssi(), online));
            row.put("firmware", StrUtil.blankToDefault(device.getFirmware(), "—"));
            row.put("door", OmeDeviceDisplayUtils.door(shadow == null ? null : shadow.getDoorState()));
            row.put("lastEvent", latestSession == null ? "—" : formatTime(latestSession.getOpenedAt()));
            row.put("fridge", model == null ? StrUtil.blankToDefault(device.getName(), "")
                    : StrUtil.blankToDefault(model.getBrand() + " " + model.getDoorType(), device.getName()));
            row.put("alerts", alertCount.getOrDefault(device.getId(), 0L));
            row.put("status", StrUtil.blankToDefault(device.getStatus(), "bound"));
            row.put("settings", buildDeviceSettings(ctx.deviceSettingMap.get(device.getId())));
            list.add(row);
        }
        return list;
    }

    private Map<String, Object> buildDeviceSettings(OmeDeviceSettingDO setting) {
        Map<String, Object> map = new LinkedHashMap<>();
        String broadcast = setting == null || StrUtil.isBlank(setting.getBroadcast()) ? "expiry" : setting.getBroadcast();
        map.put("broadcast", displayBroadcast(broadcast));
        map.put("speakerVolume", setting == null || setting.getSpeakerVolume() == null ? 60 : setting.getSpeakerVolume());
        map.put("nightMute", setting == null || setting.getNightMute() == null || Boolean.TRUE.equals(setting.getNightMute()));
        map.put("alertDoor", setting == null || setting.getAlertDoor() == null || Boolean.TRUE.equals(setting.getAlertDoor()));
        map.put("alertPower", setting == null || setting.getAlertPower() == null || Boolean.TRUE.equals(setting.getAlertPower()));
        map.put("imageConsent", setting == null || setting.getImageConsent() == null || Boolean.TRUE.equals(setting.getImageConsent()));
        map.put("voiceConsent", setting != null && Boolean.TRUE.equals(setting.getVoiceConsent()));
        map.put("roommateAck", setting != null && Boolean.TRUE.equals(setting.getRoommateAck()));
        map.put("categories", buildDeviceSettingCategories(map));
        return map;
    }

    /**
     * 按「基本功能 / 播报 / 提醒 / 隐私与授权」分组输出设备设置，供运营后台按分类展示。
     */
    private List<Map<String, Object>> buildDeviceSettingCategories(Map<String, Object> settings) {
        Map<String, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        for (OmeDeviceSettingCategoryEnum category : OmeDeviceSettingCategoryEnum.values()) {
            grouped.put(category.getKey(), new ArrayList<>());
        }
        for (Map.Entry<String, String> entry : DEVICE_SETTING_FIELD_LABELS.entrySet()) {
            String field = entry.getKey();
            OmeDeviceSettingCategoryEnum category = OmeDeviceSettingCategoryEnum.ofField(field);
            if (category == null) {
                continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", field);
            item.put("label", entry.getValue());
            item.put("value", displayDeviceSettingValue(field, settings.get(field)));
            grouped.get(category.getKey()).add(item);
        }
        List<Map<String, Object>> categories = new ArrayList<>();
        for (OmeDeviceSettingCategoryEnum category : OmeDeviceSettingCategoryEnum.values()) {
            Map<String, Object> group = new LinkedHashMap<>();
            group.put("key", category.getKey());
            group.put("name", category.getName());
            group.put("items", grouped.get(category.getKey()));
            categories.add(group);
        }
        return categories;
    }

    private String displayDeviceSettingValue(String field, Object value) {
        if ("broadcast".equals(field)) {
            return value == null ? "" : String.valueOf(value);
        }
        if ("speakerVolume".equals(field)) {
            return (value == null ? 60 : value) + "%";
        }
        boolean on = Boolean.TRUE.equals(value);
        if ("roommateAck".equals(field)) {
            return on ? "已告知" : "未告知";
        }
        return on ? "开启" : "关闭";
    }

    private String displayBroadcast(String broadcast) {
        if (broadcast == null) {
            return "只提醒临期";
        }
        return switch (broadcast) {
            case "normal" -> "正常播报";
            case "quiet" -> "安静";
            case "off" -> "不主动播报";
            default -> "只提醒临期";
        };
    }

    @Override
    public Map<String, Object> getAlertsPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        List<Map<String, Object>> rows = alertEventMapper.adminPage(page, cleanFilters(query));
        for (Map<String, Object> row : rows) {
            row.put("time", row.remove("created"));
            row.put("level", row.remove("severityLabel"));
            String detail = (String) row.remove("detailText");
            String label = (String) row.remove("itemLabel");
            String name = (String) row.remove("itemName");
            row.put("detail", StrUtil.isNotBlank(detail) ? detail : StrUtil.isNotBlank(label)
                    ? row.get("type") + "：" + label : StrUtil.isNotBlank(name) ? name + " 异常" : row.get("type"));
            row.remove("sortId");
            row.put("user", row.remove("ownerName"));
        }
        return Map.of("list", rows, "total", page.getTotal());
    }

    @Override
    public Map<String, Object> getUsersPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        Map<String, String> filters = cleanFilters(query);
        filters.put("renewBefore", LocalDateTime.now().plusDays(7).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        List<Map<String, Object>> rows = homeMemberMapper.adminPage(page, filters);
        for (Map<String, Object> row : rows) {
            row.put("mobile", row.get("phone"));
            row.put("plan", row.remove("planLabel"));
            row.put("last", row.remove("lastLogin"));
            row.remove("sortId");
        }
        return Map.of("list", rows, "total", page.getTotal());
    }

    @Override
    public Map<String, Object> getFamiliesPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        List<Map<String, Object>> rows = homeMapper.adminPage(page, cleanFilters(query));
        List<Long> ids = rows.stream().map(row -> ((Number) row.get("homeId")).longValue()).toList();
        Map<Long, List<OmeDeviceDO>> homeDevices = ids.isEmpty() ? Map.of() :
                deviceMapper.selectList(new LambdaQueryWrapper<OmeDeviceDO>()
                        .select(OmeDeviceDO::getHomeId, OmeDeviceDO::getId, OmeDeviceDO::getSn, OmeDeviceDO::getName, OmeDeviceDO::getKind)
                        .in(OmeDeviceDO::getHomeId, ids).eq(OmeDeviceDO::getStatus, "bound").orderByAsc(OmeDeviceDO::getId))
                        .stream().collect(Collectors.groupingBy(OmeDeviceDO::getHomeId));
        for (Map<String, Object> row : rows) {
            List<OmeDeviceDO> devices = homeDevices.getOrDefault(((Number) row.get("homeId")).longValue(), List.of());
            String deviceSnJoined = devices.stream()
                    .map(device -> StrUtil.blankToDefault(device.getSn(), String.valueOf(device.getId())))
                    .collect(Collectors.joining("、"));
            List<Map<String, Object>> deviceRows = new ArrayList<>();
            for (OmeDeviceDO device : devices) {
                Map<String, Object> deviceRow = new LinkedHashMap<>();
                deviceRow.put("id", StrUtil.blankToDefault(device.getSn(), String.valueOf(device.getId())));
                deviceRow.put("name", StrUtil.blankToDefault(device.getName(), ""));
                deviceRow.put("kind", StrUtil.blankToDefault(device.getKind(), "ome"));
                deviceRows.add(deviceRow);
            }
            row.put("device", StrUtil.blankToDefault(deviceSnJoined, "—"));
            row.put("devices", deviceRows);
            row.put("deviceCount", devices.size());
            row.remove("sortId");
            row.put("owner", row.remove("ownerName"));
        }
        return Map.of("list", rows, "total", page.getTotal());
    }

    private Map<String, String> cleanFilters(Map<String, String> query) {
        Map<String, String> filters = new LinkedHashMap<>();
        query.forEach((key, value) -> {
            if (StrUtil.isNotBlank(value)) {
                filters.put(key, value.trim());
            }
        });
        return filters;
    }

    @Override
    public Map<String, Object> getEventPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        Map<String, String> filters = cleanFilters(query);
        int high = omeProperties.getConfidence().getHigh();
        int mid = omeProperties.getConfidence().getMid();
        List<Map<String, Object>> rows = observationMapper.eventPage(page, filters, high, mid);
        String clip = opsSettingService.isClipDeleteEnabled() ? "识别后已删除" : "已保留";
        for (Map<String, Object> row : rows) {
            row.remove("sortId");
            row.put("user", row.remove("ownerName"));
            row.put("time", row.remove("eventTime"));
            row.put("clip", clip);
        }
        return Map.of("list", rows, "total", page.getTotal(), "high", high, "mid", mid);
    }

    @Override
    public Map<String, Object> getPendingPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        List<Map<String, Object>> rows = clarificationMapper.adminPage(page, cleanFilters(query));
        for (Map<String, Object> row : rows) {
            row.remove("sortId");
            row.put("user", row.remove("ownerName"));
            row.put("candidates", joinOptions((String) row.remove("optionsJson")));
            String created = (String) row.remove("created");
            LocalDateTime time = created == null ? null : LocalDateTime.parse(created.replace(' ', 'T'));
            row.put("putAt", formatTime(time));
            row.put("wait", waitText(time));
        }
        return Map.of("list", rows, "total", page.getTotal());
    }

    @Override
    public Map<String, Object> getCorrectionsPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        List<Map<String, Object>> rows = correctionMapper.adminPage(page, cleanFilters(query));
        for (Map<String, Object> row : rows) {
            row.put("time", row.remove("created"));
            row.put("from", row.remove("fromName"));
            row.put("to", row.remove("toName"));
            row.put("used", row.remove("usedLabel"));
            row.remove("sortId");
            row.put("user", row.remove("ownerName"));
        }
        return Map.of("list", rows, "total", page.getTotal());
    }

    @Override
    public Map<String, Object> getQuotasPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        Map<String, String> filters = cleanFilters(query);
        filters.put("period", OmeCloudQuotaMapper.currentPeriod());
        List<Map<String, Object>> rows = quotaMapper.adminPage(page, filters);
        for (Map<String, Object> row : rows) {
            row.put("degrade", "已降级".equals(row.remove("statusLabel")));
            row.putIfAbsent("recogLimit", omeProperties.getQuota().getRecogLimit());
            row.putIfAbsent("asrLimit", omeProperties.getQuota().getAsrLimit());
            row.putIfAbsent("recipeLimit", omeProperties.getQuota().getRecipeLimit());
            row.remove("sortId");
            row.put("user", row.remove("ownerName"));
        }
        return Map.of("list", rows, "total", page.getTotal());
    }

    @Override
    public Map<String, Object> getSubscriptionsPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        Map<String, String> filters = cleanFilters(query);
        filters.put("renewBefore", LocalDate.now().plusDays(7).toString());
        filters.put("defaults", String.join("、", SubscriptionPlanCatalog.allFeatures().values()));
        List<Map<String, Object>> rows = subscriptionMapper.adminPage(page, filters);
        List<Long> ids = rows.stream().map(row -> ((Number) row.get("sortId")).longValue()).toList();
        Map<Long, List<OmeSubscriptionItemDO>> bySubscription = subscriptionItemMapper.selectListBySubscriptionIds(ids)
                .stream().collect(Collectors.groupingBy(OmeSubscriptionItemDO::getSubscriptionId));
        for (Map<String, Object> row : rows) {
            Long subscriptionId = ((Number) row.get("sortId")).longValue();
            List<OmeSubscriptionItemDO> subscriptionItems = bySubscription.getOrDefault(subscriptionId, List.of());
            String planCode = (String) row.remove("planCode");
            if (subscriptionItems.isEmpty()) {
                subscriptionItems = SubscriptionPlanCatalog.defaultItems(planCode, subscriptionId);
            }
            row.remove("sortId");
            List<Map<String, Object>> itemRows = new ArrayList<>();
            for (OmeSubscriptionItemDO subscriptionItem : subscriptionItems) {
                Map<String, Object> itemRow = new LinkedHashMap<>();
                itemRow.put("code", subscriptionItem.getFeatureCode());
                itemRow.put("name", StrUtil.blankToDefault(subscriptionItem.getFeatureName(),
                        SubscriptionPlanCatalog.featureName(subscriptionItem.getFeatureCode())));
                itemRow.put("enabled", !Boolean.FALSE.equals(subscriptionItem.getEnabled()));
                itemRows.add(itemRow);
            }
            List<String> enabledNames = itemRows.stream()
                    .filter(feature -> Boolean.TRUE.equals(feature.get("enabled")))
                    .map(feature -> String.valueOf(feature.get("name")))
                    .toList();
            row.put("plan", row.remove("planName"));
            row.put("items", itemRows);
            row.put("itemSummary", String.join("、", enabledNames));
            row.put("itemCount", enabledNames.size());
            row.put("price", displayPrice((BigDecimal) row.remove("price"), (String) row.remove("billingCycle")));
        }
        return Map.of("list", rows, "total", page.getTotal());
    }

    @Override
    public Map<String, Object> getOrdersPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        List<Map<String, Object>> rows = orderMapper.adminPage(page, cleanFilters(query));
        List<Long> ids = rows.stream().map(row -> ((Number) row.get("sortId")).longValue()).toList();
        Map<Long, List<OmeOrderItemDO>> byOrder = ids.isEmpty() ? Map.of() :
                orderItemMapper.selectList(new LambdaQueryWrapper<OmeOrderItemDO>()
                        .in(OmeOrderItemDO::getOrderId, ids).orderByAsc(OmeOrderItemDO::getId))
                        .stream().collect(Collectors.groupingBy(OmeOrderItemDO::getOrderId));
        for (Map<String, Object> row : rows) {
            List<OmeOrderItemDO> orderItems = byOrder.getOrDefault(((Number) row.get("sortId")).longValue(), List.of());
            List<Map<String, Object>> itemRows = new ArrayList<>();
            int itemCount = 0;
            for (OmeOrderItemDO orderItem : orderItems) {
                int qty = orderItem.getQty() == null ? 1 : orderItem.getQty();
                double price = orderItem.getPrice() == null ? 0D : orderItem.getPrice().doubleValue();
                Map<String, Object> itemRow = new LinkedHashMap<>();
                itemRow.put("name", StrUtil.blankToDefault(orderItem.getName(), "未命名商品"));
                itemRow.put("spec", StrUtil.blankToDefault(orderItem.getSpec(), ""));
                itemRow.put("qty", qty);
                itemRow.put("price", price);
                itemRow.put("subtotal", BigDecimal.valueOf(price).multiply(BigDecimal.valueOf(qty))
                        .setScale(2, RoundingMode.HALF_UP).doubleValue());
                itemRows.add(itemRow);
                itemCount += qty;
            }
            row.put("items", itemRows);
            row.put("itemSummary", itemRows.stream().map(m -> String.valueOf(m.get("name")))
                    .collect(Collectors.joining("、")));
            row.put("skuCount", itemRows.size());
            row.put("itemCount", itemCount);
            row.put("time", row.remove("created"));
            row.put("verify", row.remove("verifyLabel"));
            row.put("jump", displayOrderJump((String) row.remove("jumpStatus")));
            row.remove("sortId");
            row.put("user", row.remove("ownerName"));
        }
        return Map.of("list", rows, "total", page.getTotal());
    }

    @Override
    public Map<String, Object> getFirmwareVersions() {
        List<String> versions = firmwareMapper.selectObjs(new QueryWrapper<OmeFirmwareDO>()
                        .select("DISTINCT version").isNotNull("version").orderByAsc("version"))
                .stream().map(Object::toString).toList();
        return Map.of("list", versions);
    }

    @Override
    public Map<String, Object> getOtaPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<OmeFirmwareDO> page = adminPage(pageNo, pageSize);
        Map<String, String> filters = cleanFilters(query);
        QueryWrapper<OmeFirmwareDO> wrapper = new QueryWrapper<>();
        String status = "CASE COALESCE(status, 'gray') WHEN 'gray' THEN '灰度中' WHEN 'full' THEN '已全量' ELSE status END";
        String selected = filters.remove("otaStatus");
        if (selected != null && !"all".equals(selected)) {
            wrapper.apply(status + " = {0}", selected);
        }
        applyTextFilters(wrapper, filters, Map.of("version", "version", "note", "note", "statusLabel", status));
        firmwareMapper.selectPage(page, wrapper.orderByDesc("id"));
        List<Map<String, Object>> list = new ArrayList<>();
        for (OmeFirmwareDO item : page.getRecords()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("version", item.getVersion());
            row.put("note", item.getNote());
            row.put("coverage", item.getCoveragePct() == null ? "0%" : item.getCoveragePct() + "%");
            row.put("status", displayFirmwareStatus(item.getStatus()));
            row.put("time", item.getPublishedAt() == null ? "" : item.getPublishedAt().format(DATE_FMT));
            list.add(row);
        }
        return Map.of("list", list, "total", page.getTotal());
    }

    @Override
    public Map<String, Object> getTicketsPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        List<Map<String, Object>> rows = ticketMapper.adminPage(page, cleanFilters(query));
        for (Map<String, Object> row : rows) {
            row.put("time", row.remove("created"));
            row.remove("sortId");
            row.put("user", row.remove("ownerName"));
        }
        return Map.of("list", rows, "total", page.getTotal());
    }

    private <T> void applyTextFilters(QueryWrapper<T> wrapper, Map<String, String> query, Map<String, String> fields) {
        Map<String, String> filters = cleanFilters(query);
        fields.forEach((key, column) -> {
            if (filters.containsKey(key)) {
                wrapper.apply("INSTR(" + column + ", {0}) > 0", filters.get(key));
            }
        });
        String keyword = filters.get("keyword");
        if (keyword != null) {
            wrapper.and(group -> fields.values().forEach(column ->
                    group.or().apply("INSTR(" + column + ", {0}) > 0", keyword)));
        }
    }

    @Override
    public Map<String, Object> getPrivacyPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<OmePrivacyAuditDO> page = adminPage(pageNo, pageSize);
        String target = """
                COALESCE(NULLIF(CONCAT_WS(' ', CASE target_type
                    WHEN 'session' THEN '会话' WHEN 'device' THEN '设备' WHEN 'user' THEN '用户'
                    WHEN 'home' THEN '家庭' WHEN 'console' THEN '运营后台' ELSE NULLIF(TRIM(target_type), '') END,
                    NULLIF(TRIM(target_id), '')), ''), '—')
                """;
        QueryWrapper<OmePrivacyAuditDO> wrapper = new QueryWrapper<>();
        applyTextFilters(wrapper, query, Map.of("id", "audit_no", "action", "action", "target", target, "result", "result"));
        privacyAuditMapper.selectPage(page, wrapper.orderByDesc("id"));
        List<Map<String, Object>> list = new ArrayList<>();
        for (OmePrivacyAuditDO item : page.getRecords()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", item.getAuditNo());
            row.put("action", item.getAction());
            // 审计对象由 targetType + targetId 组合派生，兼容旧版单列 target 展示
            row.put("target", displayPrivacyTarget(item));
            row.put("actorId", item.getActorId());
            row.put("ip", StrUtil.blankToDefault(item.getIp(), ""));
            row.put("result", item.getResult());
            row.put("time", formatTime(item.getCreateTime()));
            list.add(row);
        }
        return Map.of("list", list, "total", page.getTotal());
    }

    @Override
    public Map<String, Object> getLogsPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<OmeOpsLogDO> page = adminPage(pageNo, pageSize);
        QueryWrapper<OmeOpsLogDO> wrapper = new QueryWrapper<>();
        applyTextFilters(wrapper, query, Map.of("actor", "actor", "action", "action", "detail", "detail"));
        opsLogMapper.selectPage(page, wrapper.orderByDesc("id"));
        List<Map<String, Object>> list = new ArrayList<>();
        for (OmeOpsLogDO item : page.getRecords()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("time", formatTime(item.getCreateTime()));
            row.put("actor", item.getActor());
            row.put("action", item.getAction());
            row.put("detail", item.getDetail());
            row.put("ip", StrUtil.blankToDefault(item.getIp(), ""));
            row.put("result", StrUtil.blankToDefault(item.getResult(), "success"));
            list.add(row);
        }
        return Map.of("list", list, "total", page.getTotal());
    }

    private void loadSessionRefs(Context ctx, Collection<Long> ids) {
        List<Long> missing = ids.stream().filter(Objects::nonNull).distinct()
                .filter(id -> !ctx.sessionMap.containsKey(id)).toList();
        for (int offset = 0; offset < missing.size(); offset += 500) {
            sessionMapper.selectList(new LambdaQueryWrapper<OmeFridgeSessionDO>()
                    .select(OmeFridgeSessionDO::getId, OmeFridgeSessionDO::getHomeId, OmeFridgeSessionDO::getSessionNo)
                    .in(OmeFridgeSessionDO::getId, missing.subList(offset, Math.min(offset + 500, missing.size()))))
                    .forEach(session -> ctx.sessionMap.put(session.getId(), session));
        }
    }

    private <T> Page<T> adminPage(int pageNo, int pageSize) {
        Page<T> page = new Page<>(Math.max(1, pageNo), Math.min(100, Math.max(1, pageSize)));
        page.setOptimizeCountSql(false);
        return page;
    }

    @Override
    public Map<String, Object> getSessionPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<OmeFridgeSessionDO> page = adminPage(pageNo, pageSize);
        List<OmeFridgeSessionDO> sessions = sessionMapper.sessionPage(page, cleanFilters(query));
        return Map.of("list", buildSessions(sessions, false), "total", page.getTotal());
    }

    @Override
    public Map<String, Object> getFramePage(int pageNo, int pageSize, String keyword) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        List<Map<String, Object>> rows = sessionMapper.framePage(page, StrUtil.trimToNull(keyword));
        for (Map<String, Object> row : rows) {
            row.put("session", row.remove("sessionNo"));
            row.put("user", row.remove("ownerName"));
            row.put("time", row.remove("openedAt"));
        }
        return Map.of("list", rows, "total", page.getTotal());
    }

    @Override
    public Map<String, Object> getSessionDetail(String sessionNo) {
        OmeFridgeSessionDO session = sessionMapper.selectBySessionNo(sessionNo);
        if (session == null) {
            throw exception(SESSION_NOT_EXISTS);
        }
        return buildSessions(List.of(session), true).get(0);
    }

    private Map<Long, Long> sessionCounts(List<Map<String, Object>> rows) {
        Map<Long, Long> counts = new LinkedHashMap<>();
        for (Map<String, Object> row : rows) {
            counts.put(((Number) row.get("sid")).longValue(), ((Number) row.get("amount")).longValue());
        }
        return counts;
    }

    private List<Map<String, Object>> buildSessions(List<OmeFridgeSessionDO> sessions, boolean detail) {
        if (sessions.isEmpty()) {
            return List.of();
        }
        Context ctx = new Context();
        List<Long> deviceIds = sessions.stream().map(OmeFridgeSessionDO::getDeviceId).filter(Objects::nonNull).distinct().toList();
        List<Long> homeIds = sessions.stream().map(OmeFridgeSessionDO::getHomeId).filter(Objects::nonNull).distinct().toList();
        ctx.deviceMap = deviceIds.isEmpty() ? new HashMap<>() : deviceMapper.selectByIds(deviceIds).stream()
                .collect(Collectors.toMap(OmeDeviceDO::getId, Function.identity()));
        ctx.homeMap = homeIds.isEmpty() ? new HashMap<>() : homeMapper.selectByIds(homeIds).stream()
                .collect(Collectors.toMap(OmeHomeDO::getId, Function.identity()));
        List<Long> ownerIds = ctx.homeMap.values().stream().map(OmeHomeDO::getOwnerUserId)
                .filter(Objects::nonNull).distinct().toList();
        ctx.userMap = ownerIds.isEmpty() ? new HashMap<>() : memberUserMapper.selectByIds(ownerIds).stream()
                .collect(Collectors.toMap(MemberUserDO::getId, Function.identity()));
        List<Long> ids = convertList(sessions, OmeFridgeSessionDO::getId);
        Map<Long, Long> observationCounts = sessionCounts(observationMapper.selectMaps(new QueryWrapper<OmeObservationDO>()
                .select("session_id AS sid", "COUNT(*) AS amount").in("session_id", ids).groupBy("session_id")));
        Map<Long, Long> frameCounts = sessionCounts(mediaAssetMapper.selectMaps(new QueryWrapper<OmeMediaAssetDO>()
                .select("session_id AS sid", "COUNT(*) AS amount").in("session_id", ids)
                .eq("media_type", "vision_frame").eq("status", "uploaded").groupBy("session_id")));
        List<Map<String, Object>> list = new ArrayList<>();
        for (OmeFridgeSessionDO item : sessions) {
            OmeDeviceDO device = ctx.deviceMap.get(item.getDeviceId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", item.getSessionNo());
            row.put("device", device == null ? "" : device.getSn());
            row.put("user", ownerName(ctx, item.getHomeId()));
            row.put("userId", ownerUserId(ctx, item.getHomeId()));
            row.put("zone", displayZone(item.getZone()));
            row.put("openedAt", formatTime(item.getOpenedAt()));
            row.put("closedAt", item.getClosedAt() == null ? "—" : formatTime(item.getClosedAt()));
            row.put("duration", durationText(item.getOpenedAt(), item.getClosedAt()));
            row.put("status", displaySessionStatus(item.getStatus()));
            row.put("media", displayMediaStatus(item.getMediaStatus()));
            row.put("observations", observationCounts.getOrDefault(item.getId(), 0L));
            row.put("frameCount", frameCounts.getOrDefault(item.getId(), 0L));
            if (detail) {
                List<Map<String, Object>> frames = new ArrayList<>();
                mediaAssetMapper.selectVisionFramesBySessionId(item.getId()).stream()
                        .sorted(Comparator.comparing(frame -> frame.getFrameIndex() == null ? 0 : frame.getFrameIndex()))
                        .forEach(frame -> {
                            Map<String, Object> f = new LinkedHashMap<>();
                            f.put("id", frame.getId());
                            f.put("frameIndex", frame.getFrameIndex());
                            f.put("candidateId", frame.getCandidateId());
                            f.put("url", frame.getUrl());
                            f.put("size", frame.getSize());
                            frames.add(f);
                        });
                row.put("frames", frames);
            }
            row.put("model", StrUtil.blankToDefault(item.getModelVersion(), "—"));
            row.put("fail", StrUtil.blankToDefault(item.getFailReason(), ""));
            list.add(row);
        }
        return list;
    }

    private List<Map<String, Object>> buildShadows(Context ctx) {
        loadSessionRefs(ctx, convertList(ctx.shadows, OmeDeviceShadowDO::getLastSessionId));
        List<Map<String, Object>> list = new ArrayList<>();
        for (OmeDeviceDO device : ctx.devices) {
            OmeDeviceShadowDO shadow = ctx.shadowMap.get(device.getId());
            OmeFridgeSessionDO lastSession = shadow == null || shadow.getLastSessionId() == null
                    ? null : ctx.sessionMap.get(shadow.getLastSessionId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("device", StrUtil.blankToDefault(device.getSn(), String.valueOf(device.getId())));
            row.put("user", ownerName(ctx, device.getHomeId()));
            row.put("userId", accountUserId(ctx, device));
            boolean online = shadowService.isOnline(device, shadow);
            row.put("online", online);
            // 门/安装/供电/设备状态都由设备影子派生；状态列为英文枚举，展示时翻译中文
            row.put("door", OmeDeviceDisplayUtils.door(shadow == null ? null : shadow.getDoorState()));
            row.put("tof", shadow == null || shadow.getTofCm() == null ? "—" : shadow.getTofCm() + " cm");
            row.put("install", shadow == null ? "待检测" : OmeDeviceDisplayUtils.install(shadow.getInstallStatus()));
            row.put("power", OmeDeviceDisplayUtils.powerSource(shadow == null ? null : shadow.getPowerSource()));
            row.put("battery", shadow == null || shadow.getBattery() == null ? "—" : shadow.getBattery() + "%");
            row.put("heartbeat", shadow == null ? "—" : formatTime(shadow.getLastHeartbeatAt()));
            row.put("storage", shadow == null || shadow.getStoragePct() == null ? "—" : shadow.getStoragePct() + "%");
            row.put("wifi", OmeDeviceDisplayUtils.wifi(shadow == null ? null : shadow.getWifiRssi(), online));
            row.put("camera", shadow == null ? "未知" : OmeDeviceDisplayUtils.quality(shadow.getCameraStatus()));
            row.put("mic", shadow == null ? "未知" : OmeDeviceDisplayUtils.quality(shadow.getMicStatus()));
            row.put("speaker", shadow == null ? "未知" : OmeDeviceDisplayUtils.quality(shadow.getSpeakerStatus()));
            row.put("lastSession", lastSession == null ? "—" : lastSession.getSessionNo());
            row.put("version", shadow == null || shadow.getVersion() == null ? 0 : shadow.getVersion());
            list.add(row);
        }
        return list;
    }

    @Override
    public Map<String, Object> getInstallPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        List<Map<String, Object>> rows = installCheckMapper.adminPage(page, cleanFilters(query));
        for (Map<String, Object> row : rows) {
            row.remove("sortId");
            row.put("user", row.remove("ownerName"));
            row.put("time", row.remove("created"));
            for (String field : List.of("camera", "tof", "mic", "speaker", "network")) {
                Object value = row.get(field);
                row.put(field, Boolean.TRUE.equals(value) || value instanceof Number number && number.intValue() != 0);
            }
        }
        return Map.of("list", rows, "total", page.getTotal());
    }

    @Override
    public Map<String, Object> getBeliefsPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        List<Map<String, Object>> rows = beliefMapper.adminPage(page, cleanFilters(query));
        for (Map<String, Object> row : rows) {
            row.put("id", "BL-" + String.format("%02d", row.get("sortId")));
            row.put("home", row.remove("homeName"));
            row.put("session", row.remove("sessionNo"));
            row.put("qty", qtyText((BigDecimal) row.remove("qtyMin"), (BigDecimal) row.remove("qtyMax"),
                    (String) row.remove("unit")));
            row.remove("sortId");
            row.put("user", row.remove("ownerName"));
        }
        return Map.of("list", rows, "total", page.getTotal());
    }

    @Override
    public Map<String, Object> getVoicesPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        List<Map<String, Object>> rows = voiceMapper.adminPage(page, cleanFilters(query));
        for (Map<String, Object> row : rows) {
            row.put("session", row.remove("sessionNo"));
            row.put("time", row.remove("created"));
            row.put("confirm", row.remove("confirmLabel"));
            row.put("tools", joinTools((String) row.remove("toolsJson")));
            row.remove("sortId");
            row.put("user", row.remove("ownerName"));
        }
        return Map.of("list", rows, "total", page.getTotal());
    }

    private Map<String, Object> buildPipeline() {
        Map<String, Object> summary = pipelineJobMapper.summary();
        Number average = (Number) summary.get("avgMs");
        Map<String, Object> pipeline = new LinkedHashMap<>();
        pipeline.put("model", "vision-1.8.2");
        pipeline.put("asr", "asr-2.1.0");
        pipeline.put("queue", summary.get("queueSize"));
        pipeline.put("avg", average == null ? "—" : String.format("%.1f 秒", average.doubleValue() / 1000.0));
        pipeline.put("retry", summary.get("retries"));
        pipeline.put("dlq", pipelineDlqMapper.selectCount());
        pipeline.put("timeout", summary.get("retries"));
        return pipeline;
    }

    @Override
    public Map<String, Object> getStagesPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<OmePipelineStageDO> page = adminPage(pageNo, pageSize);
        pipelineStageMapper.selectPage(page, new LambdaQueryWrapper<OmePipelineStageDO>()
                .orderByAsc(OmePipelineStageDO::getSort, OmePipelineStageDO::getId));
        List<Map<String, Object>> stages = new ArrayList<>();
        for (OmePipelineStageDO item : page.getRecords()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", item.getName());
            row.put("ok", item.getOkCount());
            row.put("fail", item.getFailCount());
            row.put("note", item.getNote());
            stages.add(row);
        }
        return Map.of("list", stages, "total", page.getTotal());
    }

    @Override
    public Map<String, Object> getPipelinePage(int pageNo, int pageSize, Map<String, String> query) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        List<Map<String, Object>> rows = pipelineJobMapper.jobsPage(page, cleanFilters(query));
        for (Map<String, Object> row : rows) {
            Number duration = (Number) row.remove("durationMs");
            row.put("cost", displayDurationMs(duration == null ? null : duration.intValue()));
        }
        return pipelineRows(page, rows);
    }

    @Override
    public Map<String, Object> getDeadPage(int pageNo, int pageSize, Map<String, String> query) {
        Page<Map<String, Object>> page = adminPage(pageNo, pageSize);
        return pipelineRows(page, pipelineJobMapper.deadPage(page, cleanFilters(query)));
    }

    private Map<String, Object> pipelineRows(Page<?> page, List<Map<String, Object>> rows) {
        for (Map<String, Object> row : rows) {
            row.remove("sortId");
            row.put("session", row.remove("sessionNo"));
            row.put("user", row.remove("ownerName"));
            row.put("time", row.remove("created"));
        }
        return Map.of("list", rows, "total", page.getTotal());
    }


    private void addLog(String action, String detail) {
        Long actorId = SecurityFrameworkUtils.getLoginUserId();
        String actor = StrUtil.blankToDefault(SecurityFrameworkUtils.getLoginUserNickname(), "系统管理员");
        String ip = null;
        try {
            ip = ServletUtils.getClientIP();
        } catch (Exception ignored) {
            // 异步或测试上下文无 HTTP 请求时不记录 IP
        }
        opsLogMapper.insert(OmeOpsLogDO.builder()
                .actor(actor)
                .actorId(actorId)
                .ip(ip)
                .action(action)
                .detail(detail)
                .result("success")
                .build());
    }

    private OmeAlertEventDO findAlert(String id) {
        OmeAlertEventDO alert = alertEventMapper.selectByAlertNo(id);
        if (alert == null && StrUtil.isNumeric(id)) {
            alert = alertEventMapper.selectById(Long.valueOf(id));
        }
        if (alert == null) {
            throw exception(ALERT_NOT_EXISTS);
        }
        return alert;
    }

    private OmeClarificationDO findClarification(String id) {
        String raw = StrUtil.removePrefix(id, "PD-");
        OmeClarificationDO item = StrUtil.isNumeric(raw) ? clarificationMapper.selectById(Long.valueOf(raw)) : null;
        if (item == null) {
            throw exception(CLARIFICATION_NOT_EXISTS);
        }
        return item;
    }

    private OmeSubscriptionDO findSubscription(String id) {
        String raw = StrUtil.removePrefix(id, "SUB-");
        OmeSubscriptionDO item = StrUtil.isNumeric(raw) ? subscriptionMapper.selectById(Long.valueOf(raw)) : null;
        if (item == null) {
            throw exception(SUBSCRIPTION_NOT_EXISTS);
        }
        return item;
    }

    private OmeOrderDO findOrder(String id) {
        OmeOrderDO order = orderMapper.selectByOrderNo(id);
        if (order == null && StrUtil.isNumeric(id)) {
            order = orderMapper.selectById(Long.valueOf(id));
        }
        if (order == null) {
            throw exception(ORDER_NOT_EXISTS);
        }
        return order;
    }

    private String displayName(MemberUserDO user) {
        if (user == null) {
            return "";
        }
        return StrUtil.blankToDefault(user.getName(), StrUtil.blankToDefault(user.getNickname(), user.getMobile()));
    }

    private String ownerName(Context ctx, Long homeId) {
        OmeHomeDO home = homeId == null ? null : ctx.homeMap.get(homeId);
        if (home == null) {
            return "未绑定";
        }
        return StrUtil.blankToDefault(displayName(ctx.userMap.get(home.getOwnerUserId())), "未绑定");
    }

    /** 家庭户主账号编号（家庭空间类数据的所属账号） */
    private Long ownerUserId(Context ctx, Long homeId) {
        OmeHomeDO home = homeId == null ? null : ctx.homeMap.get(homeId);
        return home == null ? null : home.getOwnerUserId();
    }


    /** 设备所属账号：优先取绑定时记录的 user_id，兼容历史数据回退到户主 */
    private Long accountUserId(Context ctx, OmeDeviceDO device) {
        if (device == null) {
            return null;
        }
        if (device.getUserId() != null) {
            return device.getUserId();
        }
        return ownerUserId(ctx, device.getHomeId());
    }





    private String displayAlertType(String type) {
        if (type == null) {
            return "";
        }
        return switch (type) {
            case "door_open_timeout" -> "忘关门";
            case "offline" -> "停电";
            default -> type;
        };
    }

    private String displayAlertLevel(String severity) {
        if (severity == null) {
            return "中";
        }
        return switch (severity) {
            case "critical", "高" -> "高";
            case "warn", "中" -> "中";
            case "info", "低" -> "低";
            default -> severity;
        };
    }


    private String displaySessionStatus(String status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case "CAPTURING" -> "采集中";
            case "UPLOADING" -> "上传中";
            case "PROCESSING" -> "处理中";
            case "DONE" -> "已完成";
            case "UPLOAD_TIMEOUT" -> "上传超时";
            case "FAILED" -> "失败";
            default -> status;
        };
    }

    private String displayZone(String zone) {
        if ("cold_back".equals(zone)) {
            return "冷藏后区";
        }
        if ("freezer".equals(zone)) {
            return "冷冻区";
        }
        return "冷藏前区";
    }


    private String displayMediaStatus(String mediaStatus) {
        if (mediaStatus == null) {
            return "—";
        }
        return switch (mediaStatus) {
            case "uploading" -> "直传对象存储";
            case "deleted" -> "识别后已删除";
            case "uploaded" -> "已上传";
            case "none" -> "未上传";
            default -> mediaStatus;
        };
    }



    private String displayFirmwareStatus(String status) {
        if (status == null) {
            return "灰度中";
        }
        return switch (status) {
            case "gray" -> "灰度中";
            case "full" -> "已全量";
            default -> status;
        };
    }

    private String displayOrderJump(String status) {
        if (status == null) {
            return "";
        }
        return switch (status) {
            case "pending" -> "待跳转";
            case "done" -> "已跳转";
            case "cancelled" -> "已取消";
            default -> status;
        };
    }




    private String displayPrivacyTarget(OmePrivacyAuditDO item) {
        String typeLabel = switch (StrUtil.blankToDefault(item.getTargetType(), "")) {
            case "session" -> "会话";
            case "device" -> "设备";
            case "user" -> "用户";
            case "home" -> "家庭";
            case "console" -> "运营后台";
            default -> StrUtil.blankToDefault(item.getTargetType(), "");
        };
        if (StrUtil.isBlank(item.getTargetId())) {
            return StrUtil.blankToDefault(typeLabel, "—");
        }
        return StrUtil.isBlank(typeLabel) ? item.getTargetId() : typeLabel + " " + item.getTargetId();
    }




    private String displayPrice(BigDecimal price, String billingCycle) {
        if (price == null) {
            return "硬件内含";
        }
        String number = price.stripTrailingZeros().toPlainString();
        if ("month".equals(billingCycle)) {
            return number + " 元/月";
        }
        if ("none".equals(billingCycle)) {
            return number + " 元";
        }
        return number + " 元/年";
    }


    private String joinOptions(String optionsJson) {
        if (StrUtil.isBlank(optionsJson)) {
            return "";
        }
        try {
            List<String> options = JsonUtils.parseArray(optionsJson, String.class);
            return options == null ? optionsJson : String.join(" / ", options);
        } catch (Exception ignored) {
            return optionsJson;
        }
    }

    private String displayDurationMs(Integer durationMs) {
        if (durationMs == null) {
            return "—";
        }
        return String.format("%.1f 秒", durationMs / 1000.0);
    }




    private String qtyText(BigDecimal minimum, BigDecimal maximum, String unitName) {
        String unit = StrUtil.blankToDefault(unitName, "");
        if (minimum == null && maximum == null) {
            return "—";
        }
        String min = minimum == null ? "?" : minimum.stripTrailingZeros().toPlainString();
        String max = maximum == null ? min : maximum.stripTrailingZeros().toPlainString();
        if (min.equals(max)) {
            return min + " " + unit;
        }
        return min + "~" + max + " " + unit;
    }

    private String joinTools(String toolsJson) {
        if (StrUtil.isBlank(toolsJson)) {
            return "";
        }
        try {
            List<String> tools = JsonUtils.parseArray(toolsJson, String.class);
            return tools == null ? toolsJson : String.join(", ", tools);
        } catch (Exception ignored) {
            return toolsJson.replace("[", "").replace("]", "").replace("\"", "");
        }
    }

    private String formatTime(LocalDateTime time) {
        return time == null ? "—" : time.format(TIME_FMT);
    }

    private String waitText(LocalDateTime time) {
        if (time == null) {
            return "—";
        }
        long minutes = Math.max(1, Duration.between(time, LocalDateTime.now()).toMinutes());
        if (minutes < 60) {
            return minutes + " 分钟";
        }
        return (minutes / 60) + " 小时";
    }

    private String durationText(LocalDateTime openedAt, LocalDateTime closedAt) {
        if (openedAt == null) {
            return "—";
        }
        if (closedAt == null) {
            return "进行中";
        }
        return Duration.between(openedAt, closedAt).getSeconds() + " 秒";
    }


    private static class Context {
        private Map<Long, OmeHomeDO> homeMap;
        private List<OmeDeviceDO> devices;
        private Map<Long, OmeDeviceDO> deviceMap;
        private List<OmeDeviceShadowDO> shadows;
        private Map<Long, OmeDeviceShadowDO> shadowMap;
        private Map<Long, OmeDeviceSettingDO> deviceSettingMap;
        private final Map<Long, OmeFridgeSessionDO> latestByDevice = new LinkedHashMap<>();
        private final Map<Long, OmeFridgeSessionDO> sessionMap = new HashMap<>();
        private Map<Long, OmeFridgeModelDO> fridgeModelMap;
        private Map<Long, MemberUserDO> userMap;
    }
}
