package cn.iocoder.yudao.module.ome.dal.mysql.home;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.controller.admin.home.vo.OmeHomePageReqVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.home.OmeHomeDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.util.List;
import java.util.Map;

@Mapper
public interface OmeHomeMapper extends BaseMapperX<OmeHomeDO> {

    @Select("""
            <script>
            SELECT * FROM (
                SELECT h.id AS sortId, CONCAT('H-', h.id) AS id, h.id AS homeId, h.name,
                       COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''), usr.mobile, '') AS ownerName,
                       (SELECT COUNT(*) FROM ome_home_member m WHERE m.home_id = h.id AND m.deleted = 0
                         AND (m.status IS NULL OR m.status = 'active')) AS members,
                       COALESCE(h.city, '') AS city, CASE WHEN h.care_enabled THEN '已开启' ELSE '未开启' END AS care,
                       COALESCE(DATE_FORMAT(h.update_time, '%Y-%m-%d %H:%i'), '—') AS updated
                FROM ome_home h
                LEFT JOIN member_user usr ON usr.id = h.owner_user_id AND usr.deleted = 0
                WHERE h.deleted = 0
            ) admin_view
            <where>
                <if test="q.name != null">AND INSTR(name, #{q.name}) > 0</if>
                <if test="q.owner != null">AND INSTR(ownerName, #{q.owner}) > 0</if>
                <if test="q.device != null">AND EXISTS (SELECT 1 FROM ome_device dev WHERE dev.home_id = admin_view.homeId
                            AND dev.deleted = 0 AND dev.status = 'bound'
                            AND INSTR(COALESCE(NULLIF(TRIM(dev.sn), ''), CAST(dev.id AS CHAR)), #{q.device}) > 0)</if>
                <if test="q.city != null and q.city != 'all'">AND city = #{q.city}</if>
                <if test="q.care != null and q.care != 'all'">AND care = #{q.care}</if>
                <if test="q.keyword != null">
                    AND (INSTR(name, #{q.keyword}) > 0
                         OR INSTR(ownerName, #{q.keyword}) > 0
                         OR EXISTS (SELECT 1 FROM ome_device dev WHERE dev.home_id = admin_view.homeId
                            AND dev.deleted = 0 AND dev.status = 'bound'
                            AND INSTR(COALESCE(NULLIF(TRIM(dev.sn), ''), CAST(dev.id AS CHAR)), #{q.keyword}) > 0)
                         OR INSTR(city, #{q.keyword}) > 0)
                </if>
            </where>
            ORDER BY sortId DESC
            </script>
            """)
    List<Map<String, Object>> adminPage(Page<Map<String, Object>> page, @Param("q") Map<String, String> query);

    default PageResult<OmeHomeDO> selectPage(OmeHomePageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<OmeHomeDO>()
                .likeIfPresent(OmeHomeDO::getName, reqVO.getName())
                .eqIfPresent(OmeHomeDO::getOwnerUserId, reqVO.getOwnerUserId())
                .orderByDesc(OmeHomeDO::getId));
    }

}
