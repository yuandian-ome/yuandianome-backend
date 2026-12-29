package cn.iocoder.yudao.module.ome.controller.app.order.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.math.BigDecimal;

@Schema(description = "用户 App - 下单商品项")
@Data
public class AppOmeOrderItemReqVO {

    private String name;
    private String spec;
    private Integer qty;
    private BigDecimal price;
    private String icon;

}
