package cn.iocoder.yudao.module.ome.dal.mysql.observation;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.observation.OmeObservationDO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.Map;

import java.util.Collection;
import java.util.List;

@Mapper
public interface OmeObservationMapper extends BaseMapperX<OmeObservationDO> {

    @Select("""
            SELECT DATE_FORMAT(create_time, '%Y-%m-%d') AS dayKey, COUNT(*) AS eventCount,
                   SUM(CASE WHEN confidence >= #{high} THEN 1 ELSE 0 END) AS silentCount
            FROM ome_observation WHERE deleted = 0 AND create_time >= #{start} AND create_time < #{end}
            GROUP BY DATE_FORMAT(create_time, '%Y-%m-%d')
            """)
    List<Map<String, Object>> dailyCounts(@Param("start") LocalDateTime start,
                                          @Param("end") LocalDateTime end, @Param("high") int high);


    @Select("""
            <script>
            SELECT * FROM (
                SELECT obs.id AS sortId, CONCAT('EV-', obs.id) AS id, COALESCE(dev.sn, '') AS device,
                       COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''),
                                NULLIF(TRIM(usr.mobile), ''), '未绑定') AS ownerName,
                       home.owner_user_id AS userId, COALESCE(obs.name, '') AS item,
                       COALESCE(obs.confidence, 0) AS conf,
                       CASE WHEN COALESCE(obs.confidence, 0) >= #{high} THEN '高置信静默入库'
                            WHEN COALESCE(obs.confidence, 0) >= #{mid} THEN '中置信开口确认'
                            ELSE '低置信待确认' END AS tier,
                       COALESCE(DATE_FORMAT(obs.create_time, '%Y-%m-%d %H:%i'), '—') AS eventTime
                FROM ome_observation obs
                LEFT JOIN ome_fridge_session fs ON fs.id = obs.session_id AND fs.deleted = 0
                LEFT JOIN ome_device dev ON dev.id = obs.device_id AND dev.deleted = 0
                LEFT JOIN ome_home home ON home.id = COALESCE(fs.home_id, dev.home_id) AND home.deleted = 0
                LEFT JOIN member_user usr ON usr.id = home.owner_user_id AND usr.deleted = 0
                WHERE obs.deleted = 0
            ) events_view
            <where>
                <if test="q.id != null">AND INSTR(id, #{q.id}) > 0</if>
                <if test="q.user != null">AND INSTR(ownerName, #{q.user}) > 0</if>
                <if test="q.device != null">AND INSTR(device, #{q.device}) > 0</if>
                <if test="q.item != null">AND INSTR(item, #{q.item}) > 0</if>
                <if test="q.tier == 'high'">AND conf >= #{high}</if>
                <if test="q.tier == 'mid'">AND conf >= #{mid} AND conf &lt; #{high}</if>
                <if test="q.tier == 'low'">AND conf &lt; #{mid}</if>
                <if test="q.keyword != null">
                    AND (INSTR(id, #{q.keyword}) > 0 OR INSTR(ownerName, #{q.keyword}) > 0
                         OR INSTR(device, #{q.keyword}) > 0 OR INSTR(item, #{q.keyword}) > 0
                         OR INSTR(tier, #{q.keyword}) > 0)
                </if>
            </where>
            ORDER BY sortId DESC
            </script>
            """)
    List<Map<String, Object>> eventPage(Page<Map<String, Object>> page, @Param("q") Map<String, String> query,
                                        @Param("high") int high, @Param("mid") int mid);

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
