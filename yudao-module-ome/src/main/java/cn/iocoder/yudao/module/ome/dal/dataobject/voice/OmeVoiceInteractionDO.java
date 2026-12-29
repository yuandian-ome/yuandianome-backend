package cn.iocoder.yudao.module.ome.dal.dataobject.voice;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

@TableName("ome_voice_interaction")
@KeySequence("ome_voice_interaction_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OmeVoiceInteractionDO extends TenantBaseDO {

    @TableId
    private Long id;
    /** 发起提问时所在家庭编号（小程序/视频识别记录用于按家庭筛选消息） */
    private Long homeId;
    private Long deviceId;
    private Long sessionId;
    /** 说话人（发起账号）编号 */
    private Long userId;
    private String asrText;
    private String intent;
    private String toolsJson;
    private String responseText;
    private Integer latencyMs;
    private Boolean confirmed;
    /** 处理结果：written_back / awaiting_confirm / list_updated / broadcast / quota_degraded / command_sent / delete_denied / failed */
    // 购买相关：awaiting_confirm=已询问用户待确认；list_updated=用户同意后已加入购物车（不创建订单）
    private String result;
}
