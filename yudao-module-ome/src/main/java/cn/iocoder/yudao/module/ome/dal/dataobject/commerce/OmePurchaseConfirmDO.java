package cn.iocoder.yudao.module.ome.dal.dataobject.commerce;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.time.LocalDateTime;

/**
 * 食材购买确认：决策出需要购买的食材后，先询问用户是否同意加入购物车；
 * 用户同意才写入购物车（购物清单），不会自动下单。
 */
@TableName("ome_purchase_confirm")
@KeySequence("ome_purchase_confirm_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OmePurchaseConfirmDO extends TenantBaseDO {

    @TableId
    private Long id;
    /** 发起账号编号 */
    private Long userId;
    /** 家庭编号 */
    private Long homeId;
    /** 待加入购物车的食材列表（JSON 数组） */
    private String itemsJson;
    /** 来源：dish / voice / user */
    private String source;
    /** pending / confirmed / cancelled / expired */
    private String status;
    /** 确认时间 */
    private LocalDateTime confirmedAt;

}
