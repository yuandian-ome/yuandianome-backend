package cn.iocoder.yudao.module.ome.dal.mysql.subscription;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.subscription.OmeSubscriptionDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.util.Map;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

@Mapper
public interface OmeSubscriptionMapper extends BaseMapperX<OmeSubscriptionDO> {

    @Select("""
            <script>
            SELECT * FROM (
                SELECT sub.id AS sortId, CONCAT('SUB-', sub.id) AS id, sub.device_id AS deviceId,
                       COALESCE(NULLIF(TRIM(dev.sn), ''), CAST(dev.id AS CHAR), '—') AS device,
                       COALESCE(dev.name, '') AS deviceName, sub.user_id AS starterId,
                       COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''), usr.mobile, '未绑定') AS starter,
                       sub.plan_code AS planCode, sub.plan_name AS planName, sub.price, sub.billing_cycle AS billingCycle,
                       COALESCE(DATE_FORMAT(sub.start_time, '%Y-%m-%d %H:%i'), '—') AS startTime,
                       COALESCE(DATE_FORMAT(sub.end_time, '%Y-%m-%d'), '') AS expire,
                       CASE WHEN sub.auto_renew THEN '自动续费' ELSE '手动续费' END AS autoRenew,
                       CASE WHEN sub.status = 'renew' OR sub.end_time &lt; #{q.renewBefore} THEN '待续费'
                            ELSE '有效' END AS status
                FROM ome_subscription sub
                LEFT JOIN ome_device dev ON dev.id = sub.device_id AND dev.deleted = 0
                LEFT JOIN member_user usr ON usr.id = sub.user_id AND usr.deleted = 0
                WHERE sub.deleted = 0
            ) admin_view
            <where>
                <if test="q.id != null">AND INSTR(id, #{q.id}) > 0</if>
                <if test="q.device != null">AND INSTR(CONCAT(device, ' ', deviceName), #{q.device}) > 0</if>
                <if test="q.starter != null">AND INSTR(starter, #{q.starter}) > 0</if>
                <if test="q.plan != null and q.plan != 'all'">AND planName = #{q.plan}</if>
                <if test="q.status != null and q.status != 'all'">AND status = #{q.status}</if>
                <if test="q.keyword != null">
                    AND (INSTR(id, #{q.keyword}) > 0
                         OR INSTR(device, #{q.keyword}) > 0
                         OR INSTR(deviceName, #{q.keyword}) > 0
                         OR INSTR(starter, #{q.keyword}) > 0
                         OR INSTR(starterId, #{q.keyword}) > 0
                         OR INSTR(planName, #{q.keyword}) > 0
                         OR EXISTS (SELECT 1 FROM ome_subscription_item feature
                              WHERE feature.subscription_id = admin_view.sortId AND feature.deleted = 0
                              AND COALESCE(feature.enabled, 1) = 1 AND INSTR(feature.feature_name, #{q.keyword}) > 0)
                         OR (INSTR(#{q.defaults}, #{q.keyword}) > 0 AND NOT EXISTS
                              (SELECT 1 FROM ome_subscription_item feature WHERE feature.subscription_id = admin_view.sortId
                               AND feature.deleted = 0))
                         OR INSTR(status, #{q.keyword}) > 0)
                </if>
            </where>
            ORDER BY sortId DESC
            </script>
            """)
    List<Map<String, Object>> adminPage(Page<Map<String, Object>> page, @Param("q") Map<String, String> query);

    default OmeSubscriptionDO selectLatestByUserId(Long userId) {
        return selectOne(new LambdaQueryWrapperX<OmeSubscriptionDO>()
                .eq(OmeSubscriptionDO::getUserId, userId)
                .orderByDesc(OmeSubscriptionDO::getId)
                .last("LIMIT 1"));
    }

    default List<OmeSubscriptionDO> selectListByDeviceIds(Collection<Long> deviceIds) {
        if (deviceIds == null || deviceIds.isEmpty()) {
            return Collections.emptyList();
        }
        return selectList(new LambdaQueryWrapperX<OmeSubscriptionDO>()
                .in(OmeSubscriptionDO::getDeviceId, deviceIds)
                .orderByDesc(OmeSubscriptionDO::getId));
    }

    default List<OmeSubscriptionDO> selectListByUserId(Long userId) {
        if (userId == null) {
            return Collections.emptyList();
        }
        return selectList(new LambdaQueryWrapperX<OmeSubscriptionDO>()
                .eq(OmeSubscriptionDO::getUserId, userId)
                .orderByDesc(OmeSubscriptionDO::getId));
    }

}
