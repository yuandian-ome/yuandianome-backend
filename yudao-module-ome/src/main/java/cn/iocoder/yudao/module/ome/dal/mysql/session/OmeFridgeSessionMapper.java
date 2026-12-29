package cn.iocoder.yudao.module.ome.dal.mysql.session;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.session.OmeFridgeSessionDO;
import org.apache.ibatis.annotations.Mapper;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

@Mapper
public interface OmeFridgeSessionMapper extends BaseMapperX<OmeFridgeSessionDO> {

    default OmeFridgeSessionDO selectBySessionNo(String sessionNo) {
        return selectOne(OmeFridgeSessionDO::getSessionNo, sessionNo);
    }

    default List<OmeFridgeSessionDO> selectListBySessionNos(Collection<String> sessionNos) {
        if (sessionNos == null || sessionNos.isEmpty()) {
            return Collections.emptyList();
        }
        return selectList(new LambdaQueryWrapperX<OmeFridgeSessionDO>()
                .in(OmeFridgeSessionDO::getSessionNo, sessionNos));
    }

    default OmeFridgeSessionDO selectByDeviceIdAndRequestId(Long deviceId, String requestId) {
        if (deviceId == null || requestId == null || requestId.isBlank()) {
            return null;
        }
        return selectOne(new LambdaQueryWrapperX<OmeFridgeSessionDO>()
                .eq(OmeFridgeSessionDO::getDeviceId, deviceId)
                .eq(OmeFridgeSessionDO::getRequestId, requestId)
                .last("LIMIT 1"));
    }

    default OmeFridgeSessionDO selectLatestByHomeId(Long homeId) {
        return selectOne(new LambdaQueryWrapperX<OmeFridgeSessionDO>()
                .eq(OmeFridgeSessionDO::getHomeId, homeId)
                .orderByDesc(OmeFridgeSessionDO::getId)
                .last("LIMIT 1"));
    }

    default OmeFridgeSessionDO selectLatestOpenByDeviceId(Long deviceId) {
        return selectOne(new LambdaQueryWrapperX<OmeFridgeSessionDO>()
                .eq(OmeFridgeSessionDO::getDeviceId, deviceId)
                .isNull(OmeFridgeSessionDO::getClosedAt)
                .orderByDesc(OmeFridgeSessionDO::getId)
                .last("LIMIT 1"));
    }

    default OmeFridgeSessionDO selectLatestByDeviceId(Long deviceId) {
        return selectOne(new LambdaQueryWrapperX<OmeFridgeSessionDO>()
                .eq(OmeFridgeSessionDO::getDeviceId, deviceId)
                .orderByDesc(OmeFridgeSessionDO::getOpenedAt)
                .orderByDesc(OmeFridgeSessionDO::getId)
                .last("LIMIT 1"));
    }

    default List<OmeFridgeSessionDO> selectListByHomeIdBetween(Long homeId, LocalDateTime start, LocalDateTime endExclusive) {
        return selectList(new LambdaQueryWrapperX<OmeFridgeSessionDO>()
                .eq(OmeFridgeSessionDO::getHomeId, homeId)
                .ge(OmeFridgeSessionDO::getOpenedAt, start)
                .lt(OmeFridgeSessionDO::getOpenedAt, endExclusive)
                .orderByDesc(OmeFridgeSessionDO::getId));
    }
}
