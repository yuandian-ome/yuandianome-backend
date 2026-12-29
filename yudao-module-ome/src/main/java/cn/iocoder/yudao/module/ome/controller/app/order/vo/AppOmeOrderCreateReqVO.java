package cn.iocoder.yudao.module.ome.controller.app.order.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.util.List;

@Schema(description = "用户 App - 创建订单 Request VO")
@Data
public class AppOmeOrderCreateReqVO {

    /** 来源家庭，用于从该家庭的购物车中取待购食材 */
    private Long homeId;
    /** 购物车食材编号列表；与 items 二选一，优先按购物车下单 */
    private List<Long> cartItemIds;
    /** 直接下单的商品列表（如再次购买场景） */
    private List<AppOmeOrderItemReqVO> items;
    /** 买菜平台：京东到家 / 美团买菜 / 抖音小时达 / 盒马 */
    private String platform;
    /** 收货地址编号 */
    private Long addressId;
    /** 使用的优惠券编号，可不传 */
    private Long couponId;
    /** 订单备注 */
    private String remark;

}
