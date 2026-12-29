package cn.iocoder.yudao.module.ome.dal.dataobject.device;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

@TableName("ome_device_self_check")
@KeySequence("ome_device_self_check_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OmeDeviceSelfCheckDO extends TenantBaseDO {

    @TableId
    private Long id;
    private Long deviceId;
    /** 综合结果：ok / warn / fail */
    private String overall;
    private Integer passCount;
    private Integer warnCount;
    private Integer failCount;
    private String summary;
    /** 检测项明细 JSON 数组 */
    private String itemsJson;
}
