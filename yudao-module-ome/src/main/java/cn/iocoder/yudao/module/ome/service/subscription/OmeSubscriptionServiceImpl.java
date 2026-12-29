package cn.iocoder.yudao.module.ome.service.subscription;

import cn.hutool.core.collection.CollUtil;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.home.OmeHomeMemberDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.subscription.OmeSubscriptionDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.subscription.OmeSubscriptionItemDO;
import cn.iocoder.yudao.module.ome.dal.mysql.device.OmeDeviceMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.home.OmeHomeMemberMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.subscription.OmeSubscriptionItemMapper;
import cn.iocoder.yudao.module.ome.dal.mysql.subscription.OmeSubscriptionMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.SUBSCRIPTION_DEVICE_REQUIRED;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.SUBSCRIPTION_PLAN_NOT_EXISTS;

@Service
@Validated
public class OmeSubscriptionServiceImpl implements OmeSubscriptionService {

    @Resource
    private OmeSubscriptionMapper subscriptionMapper;
    @Resource
    private OmeSubscriptionItemMapper subscriptionItemMapper;
    @Resource
    private OmeDeviceMapper deviceMapper;
    @Resource
    private OmeHomeMemberMapper homeMemberMapper;

    @Override
    public OmeSubscriptionDO getCurrentSubscription(Long userId) {
        List<OmeSubscriptionDO> subscriptions = getAccessibleSubscriptions(userId);
        if (CollUtil.isNotEmpty(subscriptions)) {
            return subscriptions.stream()
                    .filter(this::isEffective)
                    .findFirst()
                    .orElse(subscriptions.get(0));
        }
        return subscriptionMapper.selectLatestByUserId(userId);
    }

    @Override
    public List<OmeSubscriptionDO> getAccessibleSubscriptions(Long userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        List<OmeSubscriptionDO> result = new ArrayList<>();
        Set<Long> seenIds = new LinkedHashSet<>();
        // 1. 设备维度：账号添加/可见设备（所属家庭或成员关系）上的订阅，所有关联账号都能使用
        List<OmeSubscriptionDO> deviceSubscriptions = subscriptionMapper.selectListByDeviceIds(accessibleDeviceIds(userId));
        for (OmeSubscriptionDO sub : deviceSubscriptions) {
            if (seenIds.add(sub.getId())) {
                result.add(sub);
            }
        }
        // 2. 兼容尚未回填 device_id 的历史订阅：按开启者账号兜底
        for (OmeSubscriptionDO sub : subscriptionMapper.selectListByUserId(userId)) {
            if (sub.getDeviceId() == null && seenIds.add(sub.getId())) {
                result.add(sub);
            }
        }
        result.sort(Comparator.comparing(OmeSubscriptionDO::getId, Comparator.nullsLast(Comparator.reverseOrder())));
        return result;
    }

    @Override
    public List<OmeSubscriptionItemDO> getSubscriptionItems(Long subscriptionId) {
        if (subscriptionId == null) {
            return Collections.emptyList();
        }
        return getSubscriptionItems(subscriptionMapper.selectById(subscriptionId));
    }

    @Override
    public List<OmeSubscriptionItemDO> getSubscriptionItems(OmeSubscriptionDO subscription) {
        if (subscription == null) {
            return Collections.emptyList();
        }
        List<OmeSubscriptionItemDO> items = subscriptionItemMapper.selectListBySubscriptionId(subscription.getId());
        if (CollUtil.isNotEmpty(items)) {
            return items;
        }
        // 存量订阅未落明细时按方案目录兜底
        return SubscriptionPlanCatalog.defaultItems(subscription.getPlanCode(), subscription.getId());
    }

    @Override
    public List<OmeSubscriptionItemDO> getDeviceSubscriptionItems(Long userId, Long deviceId) {
        if (userId == null || deviceId == null) {
            return Collections.emptyList();
        }
        if (!accessibleDeviceIds(userId).contains(deviceId)) {
            return Collections.emptyList();
        }
        List<OmeSubscriptionDO> subscriptions = subscriptionMapper.selectListByDeviceIds(Collections.singletonList(deviceId));
        if (CollUtil.isEmpty(subscriptions)) {
            return Collections.emptyList();
        }
        OmeSubscriptionDO effective = subscriptions.stream()
                .filter(this::isEffective)
                .findFirst()
                .orElse(null);
        if (effective == null) {
            return Collections.emptyList();
        }
        return getSubscriptionItems(effective).stream()
                .filter(item -> !Boolean.FALSE.equals(item.getEnabled()))
                .toList();
    }

    @Override
    public boolean hasDeviceFeature(Long userId, Long deviceId, String featureCode) {
        if (featureCode == null) {
            return false;
        }
        return getDeviceSubscriptionItems(userId, deviceId).stream()
                .anyMatch(item -> featureCode.equals(item.getFeatureCode()));
    }

    @Override
    public List<SubscriptionPlanCatalog.Plan> getPlans() {
        return SubscriptionPlanCatalog.plans();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public OmeSubscriptionDO orderSubscription(Long userId, String planCode) {
        String code = planCode == null || planCode.isBlank()
                ? SubscriptionPlanCatalog.PLAN_CLOUD_YEAR : planCode.trim();
        SubscriptionPlanCatalog.Plan plan = SubscriptionPlanCatalog.getPlan(code);
        if (plan == null) {
            throw exception(SUBSCRIPTION_PLAN_NOT_EXISTS);
        }
        OmeSubscriptionDO current = getCurrentSubscription(userId);
        Long deviceId = resolveOrderDeviceId(userId, current);
        if (deviceId == null) {
            throw exception(SUBSCRIPTION_DEVICE_REQUIRED);
        }
        LocalDateTime now = LocalDateTime.now();
        if (current != null) {
            // 已有订阅记录：有效期内续费顺延一年，已到期或已取消则从现在重新起算一年
            boolean effective = isEffective(current);
            LocalDateTime startTime = effective && current.getStartTime() != null ? current.getStartTime() : now;
            LocalDateTime baseEnd = effective && current.getEndTime() != null && current.getEndTime().isAfter(now)
                    ? current.getEndTime() : now;
            OmeSubscriptionDO update = new OmeSubscriptionDO();
            update.setId(current.getId());
            update.setDeviceId(deviceId);
            update.setPlanCode(plan.getPlanCode());
            update.setPlanName(plan.getPlanName());
            update.setStatus("active");
            update.setStartTime(startTime);
            update.setEndTime(baseEnd.plusYears(1));
            update.setAutoRenew(false);
            update.setPrice(plan.getPrice());
            update.setBillingCycle(plan.getBillingCycle());
            subscriptionMapper.updateById(update);
            syncSubscriptionItems(current.getId(), plan.getPlanCode());
            return subscriptionMapper.selectById(current.getId());
        }
        OmeSubscriptionDO subscription = OmeSubscriptionDO.builder()
                .deviceId(deviceId)
                .userId(userId)
                .planCode(plan.getPlanCode())
                .planName(plan.getPlanName())
                .status("active")
                .startTime(now)
                .endTime(now.plusYears(1))
                .autoRenew(false)
                .price(plan.getPrice())
                .billingCycle(plan.getBillingCycle())
                .build();
        subscriptionMapper.insert(subscription);
        syncSubscriptionItems(subscription.getId(), plan.getPlanCode());
        return subscription;
    }

    /**
     * 开通订阅归属的设备：优先沿用已有订阅绑定设备，否则取当前账号可访问的第一台已绑定设备。
     */
    private Long resolveOrderDeviceId(Long userId, OmeSubscriptionDO current) {
        if (current != null && current.getDeviceId() != null) {
            return current.getDeviceId();
        }
        return accessibleDeviceIds(userId).stream().findFirst().orElse(null);
    }

    /**
     * 按方案目录重写订阅项目明细，确保开通 / 续费后项目完整且为启用状态。
     */
    private void syncSubscriptionItems(Long subscriptionId, String planCode) {
        subscriptionItemMapper.delete(new LambdaQueryWrapperX<OmeSubscriptionItemDO>()
                .eq(OmeSubscriptionItemDO::getSubscriptionId, subscriptionId));
        for (OmeSubscriptionItemDO item : SubscriptionPlanCatalog.defaultItems(planCode, subscriptionId)) {
            subscriptionItemMapper.insert(item);
        }
    }

    /**
     * 账号可访问的设备：其作为户主/成员的家庭下已绑定设备，以及直接绑定到该账号的设备。
     */
    private Set<Long> accessibleDeviceIds(Long userId) {
        Set<Long> deviceIds = new LinkedHashSet<>();
        List<Long> homeIds = homeMemberMapper.selectListByUserId(userId).stream()
                .map(OmeHomeMemberDO::getHomeId)
                .filter(Objects::nonNull)
                .toList();
        if (CollUtil.isNotEmpty(homeIds)) {
            List<OmeDeviceDO> homeDevices = deviceMapper.selectList(new LambdaQueryWrapperX<OmeDeviceDO>()
                    .in(OmeDeviceDO::getHomeId, homeIds)
                    .eq(OmeDeviceDO::getStatus, "bound"));
            for (OmeDeviceDO device : homeDevices) {
                deviceIds.add(device.getId());
            }
        }
        List<OmeDeviceDO> ownDevices = deviceMapper.selectList(new LambdaQueryWrapperX<OmeDeviceDO>()
                .eq(OmeDeviceDO::getUserId, userId)
                .eq(OmeDeviceDO::getStatus, "bound"));
        for (OmeDeviceDO device : ownDevices) {
            deviceIds.add(device.getId());
        }
        return deviceIds;
    }

    /**
     * 订阅是否仍在有效期内：未取消、未过期且到期时间晚于当前时间（无到期时间视为长期有效）。
     */
    private boolean isEffective(OmeSubscriptionDO subscription) {
        if (subscription == null) {
            return false;
        }
        String status = subscription.getStatus();
        if ("cancelled".equalsIgnoreCase(status) || "expired".equalsIgnoreCase(status)) {
            return false;
        }
        return subscription.getEndTime() == null || subscription.getEndTime().isAfter(LocalDateTime.now());
    }

}
