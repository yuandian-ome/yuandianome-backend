package cn.iocoder.yudao.module.ome.service.guard;

import cn.iocoder.yudao.module.ome.dal.dataobject.guard.OmeAlertEventDO;

import java.time.LocalDateTime;
import java.util.List;

public interface OmeGuardService {

    List<OmeAlertEventDO> listAlerts(Long userId, Long homeId, LocalDateTime since);
}
