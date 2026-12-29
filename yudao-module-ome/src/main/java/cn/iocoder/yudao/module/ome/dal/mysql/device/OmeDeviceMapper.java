package cn.iocoder.yudao.module.ome.dal.mysql.device;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.controller.admin.device.vo.OmeDevicePageReqVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import org.apache.ibatis.annotations.Mapper;

import java.util.Collection;
import java.util.List;

@Mapper
public interface OmeDeviceMapper extends BaseMapperX<OmeDeviceDO> {

    default PageResult<OmeDeviceDO> selectPage(OmeDevicePageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<OmeDeviceDO>()
                .likeIfPresent(OmeDeviceDO::getName, reqVO.getName())
                .eqIfPresent(OmeDeviceDO::getHomeId, reqVO.getHomeId())
                .eqIfPresent(OmeDeviceDO::getKind, reqVO.getKind())
                .orderByDesc(OmeDeviceDO::getId));
    }

    default List<OmeDeviceDO> selectListByHomeIds(Collection<Long> homeIds) {
        return selectList(new LambdaQueryWrapperX<OmeDeviceDO>()
                .inIfPresent(OmeDeviceDO::getHomeId, homeIds)
                .eq(OmeDeviceDO::getStatus, "bound")
                .ne(OmeDeviceDO::getKind, "camera")
                .orderByDesc(OmeDeviceDO::getId));
    }

    default List<OmeDeviceDO> selectListByHomeId(Long homeId) {
        return selectList(new LambdaQueryWrapperX<OmeDeviceDO>()
                .eq(OmeDeviceDO::getHomeId, homeId)
                .eq(OmeDeviceDO::getStatus, "bound"));
    }

    default OmeDeviceDO selectBySn(String sn) {
        return selectOne(OmeDeviceDO::getSn, sn);
    }

    default OmeDeviceDO selectBoundBySn(String sn) {
        return selectOne(new LambdaQueryWrapperX<OmeDeviceDO>()
                .eq(OmeDeviceDO::getSn, sn)
                .eq(OmeDeviceDO::getStatus, "bound"));
    }

    /**
     * 查询已绑定且序列号以指定前缀开头的设备（用于调试环境模拟设备保活）
     */
    default List<OmeDeviceDO> selectBoundListBySnPrefix(String snPrefix) {
        return selectList(new LambdaQueryWrapperX<OmeDeviceDO>()
                .likeRightIfPresent(OmeDeviceDO::getSn, snPrefix)
                .eq(OmeDeviceDO::getStatus, "bound"));
    }

}
