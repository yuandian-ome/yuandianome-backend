package cn.iocoder.yudao.module.ome.dal.mysql.order;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.controller.admin.order.vo.OmeOrderPageReqVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.order.OmeOrderDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.util.Map;

import java.util.List;

@Mapper
public interface OmeOrderMapper extends BaseMapperX<OmeOrderDO> {

    @Select("""
            <script>
            SELECT * FROM (
                SELECT rec.id AS sortId, rec.order_no AS id, rec.user_id AS userId, COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''),
                                NULLIF(TRIM(usr.mobile), ''), '未绑定') AS ownerName,
                       COALESCE(NULLIF(TRIM(rec.channel), ''), rec.platform) AS channel, rec.platform, rec.status,
                       COALESCE(rec.amount, 0) AS amount, COALESCE(rec.freight, 0) AS freight,
                       COALESCE(rec.commission, 0) AS commission, rec.jump_status AS jumpStatus,
                       CASE rec.verify_status WHEN 'unverified' THEN '未核销' WHEN 'pending_arrival' THEN '待到货'
                            WHEN 'pending_ship' THEN '待发货' WHEN 'verified' THEN '已核销'
                            ELSE COALESCE(rec.verify_status, '') END AS verifyLabel,
                       DATE_FORMAT(rec.create_time, '%Y-%m-%d %H:%i') AS created
                FROM ome_order rec
                LEFT JOIN member_user usr ON usr.id = rec.user_id AND usr.deleted = 0
                WHERE rec.deleted = 0
            ) admin_view
            <where>
                <if test="q.id != null">AND INSTR(id, #{q.id}) > 0</if>
                <if test="q.user != null">AND INSTR(ownerName, #{q.user}) > 0</if>
                <if test="q.items != null">AND EXISTS (SELECT 1 FROM ome_order_item oi WHERE oi.order_id = admin_view.sortId
                            AND oi.deleted = 0 AND INSTR(COALESCE(NULLIF(TRIM(oi.name), ''), '未命名商品'), #{q.items}) > 0)</if>
                <if test="q.channel != null and q.channel != 'all'">AND channel = #{q.channel}</if>
                <if test="q.verify != null and q.verify != 'all'">AND verifyLabel = #{q.verify}</if>
                <if test="q.keyword != null">
                    AND (INSTR(id, #{q.keyword}) > 0
                         OR INSTR(ownerName, #{q.keyword}) > 0
                         OR INSTR(userId, #{q.keyword}) > 0
                         OR EXISTS (SELECT 1 FROM ome_order_item oi WHERE oi.order_id = admin_view.sortId
                            AND oi.deleted = 0 AND INSTR(COALESCE(NULLIF(TRIM(oi.name), ''), '未命名商品'), #{q.keyword}) > 0)
                         OR INSTR(channel, #{q.keyword}) > 0
                         OR INSTR(verifyLabel, #{q.keyword}) > 0)
                </if>
            </where>
            ORDER BY sortId DESC
            </script>
            """)
    List<Map<String, Object>> adminPage(Page<Map<String, Object>> page, @Param("q") Map<String, String> query);

    default PageResult<OmeOrderDO> selectPage(OmeOrderPageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<OmeOrderDO>()
                .eqIfPresent(OmeOrderDO::getUserId, reqVO.getUserId())
                .eqIfPresent(OmeOrderDO::getStatus, reqVO.getStatus())
                .likeIfPresent(OmeOrderDO::getOrderNo, reqVO.getOrderNo())
                .orderByDesc(OmeOrderDO::getId));
    }

    default OmeOrderDO selectByOrderNo(String orderNo) {
        return selectOne(OmeOrderDO::getOrderNo, orderNo);
    }

    default List<OmeOrderDO> selectListByUserId(Long userId) {
        return selectList(new LambdaQueryWrapperX<OmeOrderDO>()
                .eq(OmeOrderDO::getUserId, userId)
                .orderByDesc(OmeOrderDO::getId));
    }

}
