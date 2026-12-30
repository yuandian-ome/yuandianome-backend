package cn.iocoder.yudao.module.ome.dal.mysql.clarify;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.clarify.OmeClarificationDO;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Map;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

@Mapper
public interface OmeClarificationMapper extends BaseMapperX<OmeClarificationDO> {

    @Select("""
            <script>
            SELECT * FROM (
                SELECT rec.id AS sortId, CONCAT('PD-', rec.id) AS id, COALESCE(dev.sn, '') AS device,
                       COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''),
                                NULLIF(TRIM(usr.mobile), ''), '未绑定') AS ownerName,
                       home.owner_user_id AS userId, rec.options_json AS optionsJson,
                       COALESCE(NULLIF(TRIM(belief.name), ''), rec.question, '') AS guess,
                       COALESCE(belief.confidence, 0) AS conf,
                       CASE WHEN rec.urge_count > 0 THEN '已催办' ELSE '待用户确认' END AS status,
                       DATE_FORMAT(rec.create_time, '%Y-%m-%d %H:%i:%s') AS created
                FROM ome_clarification rec
                LEFT JOIN ome_fridge_session fs ON fs.id = rec.session_id AND fs.deleted = 0
                LEFT JOIN ome_inventory_belief belief ON belief.id = rec.belief_id AND belief.deleted = 0
                LEFT JOIN ome_device dev ON dev.id = rec.device_id AND dev.deleted = 0
                LEFT JOIN ome_home home ON home.id = COALESCE(fs.home_id, belief.home_id, dev.home_id) AND home.deleted = 0
                LEFT JOIN member_user usr ON usr.id = home.owner_user_id AND usr.deleted = 0
                WHERE rec.deleted = 0 AND rec.status = 'pending'
            ) records_view
            <where>
                <if test="q.user != null">AND INSTR(ownerName, #{q.user}) > 0</if>
                <if test="q.device != null">AND INSTR(device, #{q.device}) > 0</if>
                <if test="q.status != null and q.status != 'all'">AND status = #{q.status}</if>
                <if test="q.food != null">
                    AND (INSTR(guess, #{q.food}) > 0 OR INSTR(optionsJson, #{q.food}) > 0)
                </if>
                <if test="q.keyword != null">
                    AND (INSTR(ownerName, #{q.keyword}) > 0 OR INSTR(device, #{q.keyword}) > 0
                         OR INSTR(guess, #{q.keyword}) > 0 OR INSTR(optionsJson, #{q.keyword}) > 0
                         OR INSTR(status, #{q.keyword}) > 0)
                </if>
            </where>
            ORDER BY sortId DESC
            </script>
            """)
    List<Map<String, Object>> adminPage(Page<Map<String, Object>> page, @Param("q") Map<String, String> query);

    default List<OmeClarificationDO> selectPendingBySessionIds(Collection<Long> sessionIds) {
        if (sessionIds == null || sessionIds.isEmpty()) {
            return Collections.emptyList();
        }
        return selectList(new LambdaQueryWrapperX<OmeClarificationDO>()
                .in(OmeClarificationDO::getSessionId, sessionIds)
                .eq(OmeClarificationDO::getStatus, "pending")
                .orderByDesc(OmeClarificationDO::getId));
    }

    default Long selectPendingCountBySessionId(Long sessionId) {
        return selectCount(new LambdaQueryWrapperX<OmeClarificationDO>()
                .eq(OmeClarificationDO::getSessionId, sessionId)
                .eq(OmeClarificationDO::getStatus, "pending"));
    }

    /**
     * 食材被用户直接确认/修改/移除后，关闭该信念下仍在等待回答的澄清任务。
     */
    default void resolvePendingByBeliefId(Long beliefId, String status) {
        if (beliefId == null) {
            return;
        }
        update(null, new LambdaUpdateWrapper<OmeClarificationDO>()
                .eq(OmeClarificationDO::getBeliefId, beliefId)
                .eq(OmeClarificationDO::getStatus, "pending")
                .set(OmeClarificationDO::getStatus, status)
                .set(OmeClarificationDO::getAnsweredAt, LocalDateTime.now()));
    }
}
