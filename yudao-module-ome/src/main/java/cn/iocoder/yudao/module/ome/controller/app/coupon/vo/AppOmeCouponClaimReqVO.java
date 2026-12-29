package cn.iocoder.yudao.module.ome.controller.app.coupon.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

@Schema(description = "用户 App - 领取优惠券 Request VO")
@Data
public class AppOmeCouponClaimReqVO {

    private String templateId;

}
