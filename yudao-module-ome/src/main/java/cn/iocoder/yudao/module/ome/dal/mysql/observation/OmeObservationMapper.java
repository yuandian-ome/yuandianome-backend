package cn.iocoder.yudao.module.ome.dal.mysql.observation;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.observation.OmeObservationDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

@Mapper
public interface OmeObservationMapper extends BaseMapperX<OmeObservationDO> {

    default List<OmeObservationDO> selectListBySessionId(Long sessionId) {
        return selectList(OmeObservationDO::getSessionId, sessionId);
    }

    default List<OmeObservationDO> selectListBySessionIds(Collection<Long> sessionIds) {
        if (sessionIds == null || sessionIds.isEmpty()) {
            return List.of();
        }
        return selectList(new LambdaQueryWrapperX<OmeObservationDO>()
                .in(OmeObservationDO::getSessionId, sessionIds)
                .orderByDesc(OmeObservationDO::getId));
    }
}
