package cn.iocoder.yudao.module.ome.dal.dataobject.session;

import cn.iocoder.yudao.framework.tenant.core.db.TenantBaseDO;
import com.baomidou.mybatisplus.annotation.KeySequence;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.*;

import java.time.LocalDateTime;

@TableName("ome_fridge_session")
@KeySequence("ome_fridge_session_seq")
@Data
@EqualsAndHashCode(callSuper = true)
@ToString(callSuper = true)
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OmeFridgeSessionDO extends TenantBaseDO {

    @TableId
    private Long id;
    private String sessionNo;
    /** 设备重试时的幂等号；同一设备同一条 requestId 返回同一会话 */
    private String requestId;
    private Long deviceId;
    private Long homeId;
    /** cold_front / cold_back / freezer */
    private String zone;
    private String status;
    private LocalDateTime openedAt;
    private LocalDateTime closedAt;
    private LocalDateTime deviceOpenedAt;
    private LocalDateTime deviceClosedAt;
    /** 媒体状态：none / uploading / uploaded / deleted / failed */
    private String mediaStatus;
    private String modelVersion;
    private String failReason;
}
