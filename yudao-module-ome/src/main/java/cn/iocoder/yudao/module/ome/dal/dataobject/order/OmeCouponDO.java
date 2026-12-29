package cn.iocoder.yudao.module.ome.dal.dataobject.order;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

@TableName("ome_coupon")
@KeySequence("ome_coupon_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OmeCouponDO extends TenantBaseDO {

    @TableId
    private Long id;
    private Long userId;
    /** 领券活动编号（领券中心领取时写入） */
    private String templateId;
    private String platform;
    private String title;
    private BigDecimal amount;
    private BigDecimal threshold;
    /** unused / used / expired */
    private String status;
    /** 使用时间 */
    private LocalDateTime usedTime;
    /** 核销订单编号 */
    private Long orderId;
    private LocalDate expireDate;
}
