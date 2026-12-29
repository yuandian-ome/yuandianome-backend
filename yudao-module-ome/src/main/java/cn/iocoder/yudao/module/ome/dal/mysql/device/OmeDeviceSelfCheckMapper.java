package cn.iocoder.yudao.module.ome.dal.mysql.device;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceSelfCheckDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface OmeDeviceSelfCheckMapper extends BaseMapperX<OmeDeviceSelfCheckDO> {

    default OmeDeviceSelfCheckDO selectLatestByDeviceId(Long deviceId) {
        return selectOne(new LambdaQueryWrapperX<OmeDeviceSelfCheckDO>()
                .eq(OmeDeviceSelfCheckDO::getDeviceId, deviceId)
                .orderByDesc(OmeDeviceSelfCheckDO::getId)
                .last("LIMIT 1"));
    }
}
