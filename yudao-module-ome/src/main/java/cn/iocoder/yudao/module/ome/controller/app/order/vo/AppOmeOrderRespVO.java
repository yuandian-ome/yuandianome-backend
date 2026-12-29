package cn.iocoder.yudao.module.ome.controller.app.order.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Schema(description = "用户 App - 订单")
@Data
public class AppOmeOrderRespVO {

    private Long id;
    private Long userId;
    private String orderNo;
    private String platform;
    private String channel;
    private String status;
    private BigDecimal amount;
    private BigDecimal freight;
    private BigDecimal discountAmount;
    private Long couponId;
    private String couponTitle;
    private Long addressId;
    private String receiverName;
    private String receiverMobile;
    private String receiverAddress;
    private String jumpStatus;
    private String verifyStatus;
    private String itemsText;
    private LocalDateTime createTime;
    private List<AppOmeOrderItemRespVO> items;
}
