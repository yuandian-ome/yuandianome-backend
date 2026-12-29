package cn.iocoder.yudao.module.ome.service.order;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.module.ome.controller.admin.order.vo.OmeOrderPageReqVO;
import cn.iocoder.yudao.module.ome.controller.app.order.vo.AppOmeOrderCreateReqVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.order.OmeOrderDO;

import java.util.List;
import java.util.Map;

public interface OmeOrderService {

    PageResult<OmeOrderDO> getOrderPage(OmeOrderPageReqVO reqVO);

    List<OmeOrderDO> getOrderList(Long userId);

    OmeOrderDO getOrder(Long userId, Long id);

    void updateStatus(Long userId, Long id, String status);

    /**
     * 结算预览：解析购物车 / 商品、计算金额与可用优惠券，不落库。
     */
    Map<String, Object> previewOrder(Long userId, AppOmeOrderCreateReqVO reqVO);

    /**
     * 创建订单：写入订单与订单项、核销优惠券、移除已下单的购物车食材。
     */
    OmeOrderDO createOrder(Long userId, AppOmeOrderCreateReqVO reqVO);

    /** 支付订单：unpaid -> shipping */
    void payOrder(Long userId, Long id);

    /** 取消订单：unpaid / shipping -> cancelled，并返还优惠券 */
    void cancelOrder(Long userId, Long id);

    /** 确认收货：shipping / receiving -> done */
    void confirmOrder(Long userId, Long id);

    /** 支持的买菜平台列表 */
    List<Map<String, Object>> getPlatforms();

    /** 订单物流进度（按订单状态生成节点） */
    Map<String, Object> getLogistics(Long userId, Long id);

}
