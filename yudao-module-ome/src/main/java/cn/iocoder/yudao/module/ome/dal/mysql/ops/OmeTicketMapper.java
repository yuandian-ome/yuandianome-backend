package cn.iocoder.yudao.module.ome.dal.mysql.ops;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.ops.OmeTicketDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.util.List;
import java.util.Map;

@Mapper
public interface OmeTicketMapper extends BaseMapperX<OmeTicketDO> {

    @Select("""
            <script>
            SELECT * FROM (
                SELECT rec.id AS sortId, rec.ticket_no AS id, rec.user_id AS userId, rec.type, rec.detail,
                       COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''),
                                NULLIF(TRIM(usr.mobile), ''), '未绑定') AS ownerName, COALESCE(dev.sn, '') AS device,
                       CASE COALESCE(rec.status, 'open') WHEN 'open' THEN '待处理' WHEN 'processing' THEN '处理中'
                            WHEN 'done' THEN '已完成' ELSE rec.status END AS status,
                       DATE_FORMAT(rec.create_time, '%Y-%m-%d %H:%i') AS created
                FROM ome_ticket rec
                LEFT JOIN member_user usr ON usr.id = rec.user_id AND usr.deleted = 0
                LEFT JOIN ome_device dev ON dev.id = rec.device_id AND dev.deleted = 0
                WHERE rec.deleted = 0
            ) admin_view
            <where>
                <if test="q.id != null">AND INSTR(id, #{q.id}) > 0</if>
                <if test="q.user != null">AND INSTR(ownerName, #{q.user}) > 0</if>
                <if test="q.detail != null">AND INSTR(detail, #{q.detail}) > 0</if>
                <if test="q.type != null and q.type != 'all'">AND type = #{q.type}</if>
                <if test="q.status != null and q.status != 'all'">AND status = #{q.status}</if>
                <if test="q.keyword != null">
                    AND (INSTR(id, #{q.keyword}) > 0
                         OR INSTR(ownerName, #{q.keyword}) > 0
                         OR INSTR(userId, #{q.keyword}) > 0
                         OR INSTR(detail, #{q.keyword}) > 0
                         OR INSTR(type, #{q.keyword}) > 0
                         OR INSTR(status, #{q.keyword}) > 0)
                </if>
            </where>
            ORDER BY sortId DESC
            </script>
            """)
    List<Map<String, Object>> adminPage(Page<Map<String, Object>> page, @Param("q") Map<String, String> query);

    default OmeTicketDO selectByTicketNo(String ticketNo) {
        return selectOne(OmeTicketDO::getTicketNo, ticketNo);
    }
}
