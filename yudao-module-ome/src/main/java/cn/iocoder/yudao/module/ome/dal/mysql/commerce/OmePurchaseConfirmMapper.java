package cn.iocoder.yudao.module.ome.dal.mysql.commerce;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.commerce.OmePurchaseConfirmDO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface OmePurchaseConfirmMapper extends BaseMapperX<OmePurchaseConfirmDO> {

    default OmePurchaseConfirmDO selectLatestPending(Long userId, Long homeId) {
        return selectOne(new LambdaQueryWrapperX<OmePurchaseConfirmDO>()
                .eq(OmePurchaseConfirmDO::getUserId, userId)
                .eq(OmePurchaseConfirmDO::getHomeId, homeId)
                .eq(OmePurchaseConfirmDO::getStatus, "pending")
                .orderByDesc(OmePurchaseConfirmDO::getId)
                .last("LIMIT 1"));
    }

}
