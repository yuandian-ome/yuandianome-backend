package cn.iocoder.yudao.module.ome.dal.mysql.voice;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.voice.OmeVoiceInteractionDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.util.List;
import java.util.Map;

@Mapper
public interface OmeVoiceInteractionMapper extends BaseMapperX<OmeVoiceInteractionDO> {

    @Select("""
            <script>
            SELECT * FROM (
                SELECT rec.id AS sortId, CONCAT('VI-', rec.id) AS id, COALESCE(rec.user_id, home.owner_user_id) AS userId,
                       COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''),
                                NULLIF(TRIM(usr.mobile), ''), '未绑定') AS ownerName, COALESCE(dev.sn, '') AS device,
                       COALESCE(fs.session_no, '—') AS sessionNo, rec.asr_text AS asr, rec.tools_json AS toolsJson,
                       rec.response_text AS reply, rec.latency_ms AS latency,
                       CASE WHEN rec.confirmed THEN '已确认' ELSE '待用户确认' END AS confirmLabel,
                       CASE rec.intent WHEN 'clarify_confirm' THEN '澄清确认'
                            WHEN 'dish_check' THEN '点菜判断'
                            WHEN 'dish_request' THEN '点菜判断'
                            WHEN 'restock_confirm' THEN '确认补货'
                            WHEN 'inventory_query' THEN '查询食材'
                            WHEN 'query_inventory' THEN '查询食材'
                            WHEN 'recommend_meal' THEN '今日搭配'
                            WHEN 'device_control' THEN '设备控制'
                            WHEN 'delete_record' THEN '删除记录'
                            WHEN 'degraded' THEN '配额降级'
                            ELSE COALESCE(rec.intent, '') END AS intent,
                       CASE rec.result WHEN 'written_back' THEN '已写回食材状态'
                            WHEN 'answered' THEN '已答复'
                            WHEN 'awaiting_confirm' THEN '等待口头确认'
                            WHEN 'list_updated' THEN '清单已更新'
                            WHEN 'broadcast' THEN '已播报'
                            WHEN 'quota_degraded' THEN '配额降级'
                            WHEN 'command_sent' THEN '指令已下发'
                            WHEN 'delete_denied' THEN '未执行删除'
                            WHEN 'timeout_fallback' THEN '超时兜底'
                            WHEN 'failed' THEN '处理失败'
                            ELSE COALESCE(rec.result, '') END AS result,
                       DATE_FORMAT(rec.create_time, '%Y-%m-%d %H:%i') AS created
                FROM ome_voice_interaction rec
                LEFT JOIN ome_device dev ON dev.id = rec.device_id AND dev.deleted = 0
                LEFT JOIN ome_fridge_session fs ON fs.id = rec.session_id AND fs.deleted = 0
                LEFT JOIN ome_home home ON home.id = COALESCE(dev.home_id, fs.home_id, rec.home_id) AND home.deleted = 0
                LEFT JOIN member_user usr ON usr.id = COALESCE(rec.user_id, home.owner_user_id) AND usr.deleted = 0
                WHERE rec.deleted = 0
            ) admin_view
            <where>
                <if test="q.id != null">AND INSTR(id, #{q.id}) > 0</if>
                <if test="q.user != null">AND INSTR(ownerName, #{q.user}) > 0</if>
                <if test="q.device != null">AND INSTR(device, #{q.device}) > 0</if>
                <if test="q.asr != null">AND INSTR(asr, #{q.asr}) > 0</if>
                <if test="q.intent != null and q.intent != 'all'">AND intent = #{q.intent}</if>
                <if test="q.result != null and q.result != 'all'">AND result = #{q.result}</if>
                <if test="q.keyword != null">
                    AND (INSTR(id, #{q.keyword}) > 0
                         OR INSTR(ownerName, #{q.keyword}) > 0
                         OR INSTR(device, #{q.keyword}) > 0
                         OR INSTR(asr, #{q.keyword}) > 0
                         OR INSTR(intent, #{q.keyword}) > 0
                         OR INSTR(result, #{q.keyword}) > 0)
                </if>
            </where>
            ORDER BY sortId DESC
            </script>
            """)
    List<Map<String, Object>> adminPage(Page<Map<String, Object>> page, @Param("q") Map<String, String> query);
}
