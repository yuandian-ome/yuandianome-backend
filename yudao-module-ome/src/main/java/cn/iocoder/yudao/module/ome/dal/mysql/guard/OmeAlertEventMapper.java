package cn.iocoder.yudao.module.ome.dal.mysql.guard;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.guard.OmeAlertEventDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.util.Map;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OmeAlertEventMapper extends BaseMapperX<OmeAlertEventDO> {

    @Select("""
            <script>
            SELECT * FROM (
                SELECT rec.id AS sortId, COALESCE(NULLIF(rec.alert_no, ''), CONCAT('AL-', rec.id)) AS id,
                       home.owner_user_id AS userId, COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''),
                                NULLIF(TRIM(usr.mobile), ''), '未绑定') AS ownerName,
                       COALESCE(NULLIF(dev.sn, ''), CAST(dev.id AS CHAR), '') AS device,
                       CASE rec.type WHEN 'door_open_timeout' THEN '忘关门' WHEN 'offline' THEN '停电' ELSE rec.type END AS type,
                       CASE rec.severity WHEN 'critical' THEN '高' WHEN 'warn' THEN '中' WHEN 'info' THEN '低'
                            ELSE COALESCE(rec.severity, '中') END AS severityLabel,
                       CASE COALESCE(rec.status, 'open') WHEN 'open' THEN '待处理' WHEN 'acked' THEN '处理中'
                            WHEN 'closed' THEN '已关闭' ELSE rec.status END AS status,
                       JSON_UNQUOTE(JSON_EXTRACT(rec.payload_json, '$.detail')) AS detailText,
                       JSON_UNQUOTE(JSON_EXTRACT(rec.payload_json, '$.label')) AS itemLabel,
                       JSON_UNQUOTE(JSON_EXTRACT(rec.payload_json, '$.name')) AS itemName,
                       DATE_FORMAT(rec.create_time, '%Y-%m-%d %H:%i') AS created
                FROM ome_alert_event rec
                LEFT JOIN ome_home home ON home.id = rec.home_id AND home.deleted = 0
                LEFT JOIN member_user usr ON usr.id = home.owner_user_id AND usr.deleted = 0
                LEFT JOIN ome_device dev ON dev.id = rec.device_id AND dev.deleted = 0
                WHERE rec.deleted = 0
            ) admin_view
            <where>
                <if test="q.id != null">AND INSTR(id, #{q.id}) > 0</if>
                <if test="q.user != null">AND INSTR(ownerName, #{q.user}) > 0</if>
                <if test="q.device != null">AND INSTR(device, #{q.device}) > 0</if>
                <if test="q.type != null and q.type != 'all'">AND type = #{q.type}</if>
                <if test="q.level != null and q.level != 'all'">AND severityLabel = #{q.level}</if>
                <if test="q.status != null and q.status != 'all'">AND status = #{q.status}</if>
                <if test="q.keyword != null">
                    AND (INSTR(id, #{q.keyword}) > 0
                         OR INSTR(ownerName, #{q.keyword}) > 0
                         OR INSTR(device, #{q.keyword}) > 0
                         OR INSTR(type, #{q.keyword}) > 0
                         OR INSTR(detailText, #{q.keyword}) > 0
                         OR INSTR(itemLabel, #{q.keyword}) > 0
                         OR INSTR(itemName, #{q.keyword}) > 0
                         OR INSTR(status, #{q.keyword}) > 0)
                </if>
            </where>
            ORDER BY sortId DESC
            </script>
            """)
    List<Map<String, Object>> adminPage(Page<Map<String, Object>> page, @Param("q") Map<String, String> query);

    default OmeAlertEventDO selectByAlertNo(String alertNo) {
        return selectOne(OmeAlertEventDO::getAlertNo, alertNo);
    }

    default List<OmeAlertEventDO> selectListByHomeIdSince(Long homeId, LocalDateTime since) {
        return selectList(new LambdaQueryWrapperX<OmeAlertEventDO>()
                .eq(OmeAlertEventDO::getHomeId, homeId)
                .geIfPresent(OmeAlertEventDO::getCreateTime, since)
                .orderByDesc(OmeAlertEventDO::getId));
    }

    default List<OmeAlertEventDO> selectOpenByDeviceIdAndType(Long deviceId, String type) {
        return selectList(new LambdaQueryWrapperX<OmeAlertEventDO>()
                .eq(OmeAlertEventDO::getDeviceId, deviceId)
                .eq(OmeAlertEventDO::getType, type)
                .in(OmeAlertEventDO::getStatus, List.of("open", "acked"))
                .orderByDesc(OmeAlertEventDO::getId));
    }
}
