package cn.iocoder.yudao.module.ome.service.guard;

import cn.iocoder.yudao.module.ome.dal.dataobject.guard.OmeAlertEventDO;
import cn.iocoder.yudao.module.ome.dal.dataobject.home.OmeHomeDO;
import cn.iocoder.yudao.module.ome.dal.mysql.guard.OmeAlertEventMapper;
import cn.iocoder.yudao.module.ome.service.home.OmeHomeService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class OmeGuardServiceImpl implements OmeGuardService {

    @Resource
    private OmeHomeService homeService;
    @Resource
    private OmeAlertEventMapper alertEventMapper;

    @Override
    public List<OmeAlertEventDO> listAlerts(Long userId, Long homeId, LocalDateTime since) {
        Long resolved = resolveHomeId(userId, homeId);
        homeService.validateHomeAccess(userId, resolved);
        return alertEventMapper.selectListByHomeIdSince(resolved, since);
    }

    private Long resolveHomeId(Long userId, Long homeId) {
        if (homeId != null) {
            return homeId;
        }
        List<OmeHomeDO> homes = homeService.getHomeListByUserId(userId);
        return homes.isEmpty() ? null : homes.get(0).getId();
    }
}
