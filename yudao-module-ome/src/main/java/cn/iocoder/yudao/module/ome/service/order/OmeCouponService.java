package cn.iocoder.yudao.module.ome.service.order;

import cn.iocoder.yudao.module.ome.dal.dataobject.order.OmeCouponDO;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 用户优惠券服务：领券中心、我的优惠券与下单核销。
 */
public interface OmeCouponService {

    /** 获得当前用户的全部优惠券（自动将过期的未使用券标记为 expired） */
    List<OmeCouponDO> getCouponList(Long userId);

    /** 领券中心：当前可领取的优惠券活动（含是否已领取） */
    List<Map<String, Object>> getAvailableCoupons(Long userId);

    /** 领取指定活动优惠券 */
    OmeCouponDO claimCoupon(Long userId, String templateId);

    /** 当前用户在该平台、该商品金额下可用的优惠券 */
    List<OmeCouponDO> getUsableCoupons(Long userId, String platform, BigDecimal goodsAmount);

    /** 校验优惠券是否可用于本次下单，不可用时抛出业务异常 */
    OmeCouponDO validateForOrder(Long userId, Long couponId, String platform, BigDecimal goodsAmount);

    /** 下单后核销优惠券 */
    void markUsed(Long couponId, Long orderId);

    /** 取消订单后返还优惠券 */
    void restoreCoupon(Long couponId, Long orderId);

}
