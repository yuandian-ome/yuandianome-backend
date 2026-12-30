package cn.iocoder.yudao.module.ome.dal.mysql.ops;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.ops.OmeCorrectionDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.util.List;
import java.util.Map;

@Mapper
public interface OmeCorrectionMapper extends BaseMapperX<OmeCorrectionDO> {

    @Select("""
            <script>
            SELECT * FROM (
                SELECT rec.id AS sortId, rec.correction_no AS id, rec.user_id AS userId,
                       rec.from_name AS fromName, rec.to_name AS toName, COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''),
                                NULLIF(TRIM(usr.mobile), ''), '未绑定') AS ownerName,
                       CASE rec.source WHEN 'user' THEN '用户点选确认' WHEN 'app_rename' THEN 'App 改名'
                            WHEN 'voice' THEN '语音短答' WHEN 'ops' THEN '运营修正' ELSE COALESCE(rec.source, '') END AS source,
                       CASE COALESCE(rec.used_status, 'pending') WHEN 'pending' THEN '待审核'
                            WHEN 'adopted' THEN '已回流训练集' ELSE rec.used_status END AS usedLabel,
                       DATE_FORMAT(rec.create_time, '%Y-%m-%d %H:%i') AS created
                FROM ome_correction rec
                LEFT JOIN member_user usr ON usr.id = rec.user_id AND usr.deleted = 0
                WHERE rec.deleted = 0
            ) admin_view
            <where>
                <if test="q.id != null">AND INSTR(id, #{q.id}) > 0</if>
                <if test="q.user != null">AND INSTR(ownerName, #{q.user}) > 0</if>
                <if test="q.from != null">AND INSTR(fromName, #{q.from}) > 0</if>
                <if test="q.to != null">AND INSTR(toName, #{q.to}) > 0</if>
                <if test="q.source != null and q.source != 'all'">AND source = #{q.source}</if>
                <if test="q.used != null and q.used != 'all'">AND usedLabel = #{q.used}</if>
                <if test="q.keyword != null">
                    AND (INSTR(id, #{q.keyword}) > 0
                         OR INSTR(ownerName, #{q.keyword}) > 0
                         OR INSTR(fromName, #{q.keyword}) > 0
                         OR INSTR(toName, #{q.keyword}) > 0
                         OR INSTR(source, #{q.keyword}) > 0
                         OR INSTR(usedLabel, #{q.keyword}) > 0)
                </if>
            </where>
            ORDER BY sortId DESC
            </script>
            """)
    List<Map<String, Object>> adminPage(Page<Map<String, Object>> page, @Param("q") Map<String, String> query);

    default OmeCorrectionDO selectByCorrectionNo(String correctionNo) {
        return selectOne(OmeCorrectionDO::getCorrectionNo, correctionNo);
    }
}
