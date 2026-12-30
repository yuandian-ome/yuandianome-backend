package cn.iocoder.yudao.module.ome.dal.mysql.home;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.home.OmeHomeMemberDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.util.Map;

import java.util.List;

@Mapper
public interface OmeHomeMemberMapper extends BaseMapperX<OmeHomeMemberDO> {

    @Select("""
            <script>
            SELECT * FROM (
                SELECT usr.id AS sortId, CONCAT('U', usr.id) AS id, usr.id AS userId,
                       COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''), usr.mobile, '') AS name,
                       COALESCE(usr.nickname, '') AS nickname, COALESCE(usr.name, '') AS realName,
                       COALESCE(usr.mobile, '') AS phone, COALESCE(usr.email, '') AS email,
                       COALESCE(usr.sex, 0) AS sex, COALESCE(DATE_FORMAT(usr.birthday, '%Y-%m-%d'), '') AS birthday,
                       COALESCE(usr.mark, '') AS mark, COALESCE(shared.deviceCount, 0) AS devices,
                       CASE WHEN sub.id IS NULL THEN '未订阅'
                            WHEN sub.status = 'renew' OR sub.end_time &lt; #{q.renewBefore} THEN '待续费'
                            WHEN sub.plan_code = 'cloud_year' THEN '已订阅'
                            ELSE COALESCE(NULLIF(TRIM(sub.plan_name), ''), '首年含云') END AS planLabel,
                       COALESCE(usr.status, 0) AS statusCode,
                       CASE WHEN usr.status = 0 THEN '正常' ELSE '停用' END AS status,
                       COALESCE(DATE_FORMAT(usr.login_date, '%Y-%m-%d %H:%i'), '—') AS lastLogin
                FROM member_user usr
                LEFT JOIN (
                    SELECT membership.accountId, COUNT(DISTINCT dev.id) AS deviceCount, MAX(service.id) AS subId
                    FROM (
                        SELECT h.owner_user_id AS accountId, h.id AS homeId FROM ome_home h WHERE h.deleted = 0
                        UNION
                        SELECT m.user_id AS accountId, m.home_id AS homeId FROM ome_home_member m
                        JOIN ome_home h ON h.id = m.home_id AND h.deleted = 0
                        WHERE m.deleted = 0 AND (m.status IS NULL OR m.status = 'active')
                    ) membership
                    JOIN ome_device dev ON dev.home_id = membership.homeId AND dev.deleted = 0 AND dev.status = 'bound'
                    LEFT JOIN ome_subscription service ON service.device_id = dev.id AND service.deleted = 0
                    GROUP BY membership.accountId
                ) shared ON shared.accountId = usr.id
                LEFT JOIN ome_subscription sub ON sub.deleted = 0 AND sub.id = COALESCE(shared.subId,
                    (SELECT MAX(personal.id) FROM ome_subscription personal WHERE personal.user_id = usr.id AND personal.deleted = 0))
                WHERE usr.deleted = 0
            ) admin_view
            <where>
                <if test="q.id != null">AND INSTR(id, #{q.id}) > 0</if>
                <if test="q.name != null">AND INSTR(name, #{q.name}) > 0</if>
                <if test="q.phone != null">AND INSTR(phone, #{q.phone}) > 0</if>
                <if test="q.plan != null and q.plan != 'all'">AND planLabel = #{q.plan}</if>
                <if test="q.keyword != null">
                    AND (INSTR(id, #{q.keyword}) > 0
                         OR INSTR(name, #{q.keyword}) > 0
                         OR INSTR(phone, #{q.keyword}) > 0
                         OR INSTR(planLabel, #{q.keyword}) > 0)
                </if>
            </where>
            ORDER BY sortId DESC
            </script>
            """)
    List<Map<String, Object>> adminPage(Page<Map<String, Object>> page, @Param("q") Map<String, String> query);

    default List<OmeHomeMemberDO> selectListByUserId(Long userId) {
        return selectList(new LambdaQueryWrapperX<OmeHomeMemberDO>()
                .eq(OmeHomeMemberDO::getUserId, userId)
                .eq(OmeHomeMemberDO::getStatus, "active"));
    }

    default OmeHomeMemberDO selectByHomeIdAndUserId(Long homeId, Long userId) {
        return selectOne(new LambdaQueryWrapperX<OmeHomeMemberDO>()
                .eq(OmeHomeMemberDO::getHomeId, homeId)
                .eq(OmeHomeMemberDO::getUserId, userId)
                .eq(OmeHomeMemberDO::getStatus, "active"));
    }

    default List<OmeHomeMemberDO> selectListByHomeId(Long homeId) {
        return selectList(new LambdaQueryWrapperX<OmeHomeMemberDO>()
                .eq(OmeHomeMemberDO::getHomeId, homeId)
                .eq(OmeHomeMemberDO::getStatus, "active"));
    }

    default void deleteByUserId(Long userId) {
        delete(OmeHomeMemberDO::getUserId, userId);
    }

    default void deleteByHomeId(Long homeId) {
        delete(new LambdaQueryWrapperX<OmeHomeMemberDO>()
                .eq(OmeHomeMemberDO::getHomeId, homeId));
    }

}
