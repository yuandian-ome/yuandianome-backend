package cn.iocoder.yudao.module.ome.controller.app.coupon;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.ome.controller.app.coupon.vo.AppOmeCouponClaimReqVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.order.OmeCouponDO;
import cn.iocoder.yudao.module.ome.service.order.OmeCouponService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;

@Tag(name = "用户 App - 优惠券")
@RestController
@RequestMapping("/ome/coupon")
@Validated
public class AppOmeCouponController {

    @Resource
    private OmeCouponService couponService;

    @GetMapping("/list")
    @Operation(summary = "获得当前用户优惠券")
    public CommonResult<List<OmeCouponDO>> getCouponList() {
        return success(couponService.getCouponList(getLoginUserId()));
    }

    @GetMapping("/available")
    @Operation(summary = "领券中心：可获得当前可领取的优惠券活动")
    public CommonResult<List<Map<String, Object>>> getAvailableCoupons() {
        return success(couponService.getAvailableCoupons(getLoginUserId()));
    }

    @PostMapping("/claim")
    @Operation(summary = "领取优惠券")
    public CommonResult<OmeCouponDO> claimCoupon(@RequestBody AppOmeCouponClaimReqVO reqVO) {
        return success(couponService.claimCoupon(getLoginUserId(), reqVO.getTemplateId()));
    }
}
