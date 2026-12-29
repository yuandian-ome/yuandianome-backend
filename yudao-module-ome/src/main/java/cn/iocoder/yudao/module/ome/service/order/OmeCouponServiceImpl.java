package cn.iocoder.yudao.module.ome.service.order;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.module.ome.dal.dataobject.order.OmeCouponDO;
import cn.iocoder.yudao.module.ome.dal.mysql.order.OmeCouponMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.COUPON_ALREADY_CLAIMED;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.COUPON_NOT_AVAILABLE;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.COUPON_NOT_EXISTS;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.COUPON_PLATFORM_MISMATCH;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.COUPON_TEMPLATE_NOT_EXISTS;
import static cn.iocoder.yudao.module.ome.enums.ErrorCodeConstants.COUPON_THRESHOLD_NOT_MET;

@Service
@Validated
public class OmeCouponServiceImpl implements OmeCouponService {

    @Resource
    private OmeCouponMapper couponMapper;

    @Override
    public List<OmeCouponDO> getCouponList(Long userId) {
        List<OmeCouponDO> list = couponMapper.selectListByUserId(userId);
        List<OmeCouponDO> result = new ArrayList<>(list.size());
        LocalDate today = LocalDate.now();
        for (OmeCouponDO coupon : list) {
            if ("unused".equals(coupon.getStatus())
                    && coupon.getExpireDate() != null && coupon.getExpireDate().isBefore(today)) {
                OmeCouponDO update = new OmeCouponDO();
                update.setId(coupon.getId());
                update.setStatus("expired");
                couponMapper.updateById(update);
                coupon.setStatus("expired");
            }
            result.add(coupon);
        }
        return result;
    }

    @Override
    public List<Map<String, Object>> getAvailableCoupons(Long userId) {
        Map<String, Boolean> claimedMap = new HashMap<>();
        for (OmeCouponDO coupon : couponMapper.selectListByUserId(userId)) {
            if (StrUtil.isNotBlank(coupon.getTemplateId())) {
                claimedMap.put(coupon.getTemplateId(), true);
            }
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (CouponTemplateCatalog.Template template : CouponTemplateCatalog.TEMPLATES) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", template.id());
            row.put("platform", template.platform());
            row.put("title", template.title());
            row.put("amount", template.amount());
            row.put("threshold", template.threshold());
            row.put("expireDays", template.expireDays());
            row.put("description", template.description());
            row.put("claimed", claimedMap.getOrDefault(template.id(), false));
            result.add(row);
        }
        return result;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public OmeCouponDO claimCoupon(Long userId, String templateId) {
        CouponTemplateCatalog.Template template = CouponTemplateCatalog.findById(StrUtil.trim(templateId));
        if (template == null) {
            throw exception(COUPON_TEMPLATE_NOT_EXISTS);
        }
        if (couponMapper.selectByUserIdAndTemplateId(userId, template.id()) != null) {
            throw exception(COUPON_ALREADY_CLAIMED);
        }
        OmeCouponDO coupon = OmeCouponDO.builder()
                .userId(userId)
                .templateId(template.id())
                .platform(template.platform())
                .title(template.title())
                .amount(template.amount())
                .threshold(template.threshold())
                .status("unused")
                .expireDate(LocalDate.now().plusDays(template.expireDays()))
                .build();
        couponMapper.insert(coupon);
        return coupon;
    }

    @Override
    public List<OmeCouponDO> getUsableCoupons(Long userId, String platform, BigDecimal goodsAmount) {
        List<OmeCouponDO> result = new ArrayList<>();
        BigDecimal amount = goodsAmount == null ? BigDecimal.ZERO : goodsAmount;
        for (OmeCouponDO coupon : getCouponList(userId)) {
            if (!"unused".equals(coupon.getStatus())) {
                continue;
            }
            if (!StrUtil.equals(platform, coupon.getPlatform())) {
                continue;
            }
            BigDecimal threshold = coupon.getThreshold() == null ? BigDecimal.ZERO : coupon.getThreshold();
            if (amount.compareTo(threshold) < 0) {
                continue;
            }
            result.add(coupon);
        }
        result.sort((a, b) -> b.getAmount().compareTo(a.getAmount()));
        return result;
    }

    @Override
    public OmeCouponDO validateForOrder(Long userId, Long couponId, String platform, BigDecimal goodsAmount) {
        OmeCouponDO coupon = couponMapper.selectById(couponId);
        if (coupon == null || !userId.equals(coupon.getUserId())) {
            throw exception(COUPON_NOT_EXISTS);
        }
        if ("unused".equals(coupon.getStatus())
                && coupon.getExpireDate() != null && coupon.getExpireDate().isBefore(LocalDate.now())) {
            OmeCouponDO update = new OmeCouponDO();
            update.setId(coupon.getId());
            update.setStatus("expired");
            couponMapper.updateById(update);
            coupon.setStatus("expired");
        }
        if (!"unused".equals(coupon.getStatus())) {
            throw exception(COUPON_NOT_AVAILABLE);
        }
        if (!StrUtil.equals(platform, coupon.getPlatform())) {
            throw exception(COUPON_PLATFORM_MISMATCH);
        }
        BigDecimal threshold = coupon.getThreshold() == null ? BigDecimal.ZERO : coupon.getThreshold();
        if (goodsAmount == null || goodsAmount.compareTo(threshold) < 0) {
            throw exception(COUPON_THRESHOLD_NOT_MET);
        }
        return coupon;
    }

    @Override
    public void markUsed(Long couponId, Long orderId) {
        OmeCouponDO update = new OmeCouponDO();
        update.setId(couponId);
        update.setStatus("used");
        update.setUsedTime(LocalDateTime.now());
        update.setOrderId(orderId);
        couponMapper.updateById(update);
    }

    @Override
    public void restoreCoupon(Long couponId, Long orderId) {
        if (couponId == null) {
            return;
        }
        OmeCouponDO coupon = couponMapper.selectById(couponId);
        if (coupon == null || !"used".equals(coupon.getStatus())) {
            return;
        }
        if (orderId != null && coupon.getOrderId() != null && !orderId.equals(coupon.getOrderId())) {
            return;
        }
        OmeCouponDO update = new OmeCouponDO();
        update.setId(coupon.getId());
        boolean expired = coupon.getExpireDate() != null && coupon.getExpireDate().isBefore(LocalDate.now());
        update.setStatus(expired ? "expired" : "unused");
        // MyBatis-Plus 默认忽略 null 字段，使用空值更新器清空关联
        com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<OmeCouponDO> wrapper =
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<OmeCouponDO>()
                        .eq(OmeCouponDO::getId, coupon.getId())
                        .set(OmeCouponDO::getStatus, expired ? "expired" : "unused")
                        .set(OmeCouponDO::getUsedTime, null)
                        .set(OmeCouponDO::getOrderId, null);
        couponMapper.update(null, wrapper);
    }

}
