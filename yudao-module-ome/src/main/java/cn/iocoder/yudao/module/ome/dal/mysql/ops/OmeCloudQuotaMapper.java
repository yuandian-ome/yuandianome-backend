package cn.iocoder.yudao.module.ome.dal.mysql.ops;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.ops.OmeCloudQuotaDO;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.util.Map;

import java.time.YearMonth;
import java.util.Collection;
import java.util.List;

@Mapper
public interface OmeCloudQuotaMapper extends BaseMapperX<OmeCloudQuotaDO> {

    @Select("""
            <script>
            SELECT * FROM (
                SELECT quota.id AS sortId, quota.home_id AS homeId, home.owner_user_id AS userId,
                       COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''),
                                NULLIF(TRIM(usr.mobile), ''), '未绑定') AS ownerName,
                       COALESCE(quota.recog_used, 0) AS recog, quota.recog_limit AS recogLimit,
                       COALESCE(quota.asr_used, 0) AS asr, quota.asr_limit AS asrLimit,
                       COALESCE(quota.recipe_used, 0) AS recipe, quota.recipe_limit AS recipeLimit,
                       COALESCE(quota.cost, 0) AS cost,
                       CASE WHEN quota.degrade THEN '已降级' ELSE '正常' END AS statusLabel
                FROM ome_cloud_quota quota
                JOIN ome_home home ON home.id = quota.home_id AND home.deleted = 0
                LEFT JOIN member_user usr ON usr.id = home.owner_user_id AND usr.deleted = 0
                WHERE quota.deleted = 0 AND quota.period = #{q.period}
            ) admin_view
            <where>
                <if test="q.user != null">AND INSTR(ownerName, #{q.user}) > 0</if>
                <if test="q.status != null and q.status != 'all'">AND statusLabel = #{q.status}</if>
                <if test="q.keyword != null">
                    AND (INSTR(ownerName, #{q.keyword}) > 0
                         OR INSTR(userId, #{q.keyword}) > 0
                         OR INSTR(statusLabel, #{q.keyword}) > 0)
                </if>
            </where>
            ORDER BY sortId DESC
            </script>
            """)
    List<Map<String, Object>> adminPage(Page<Map<String, Object>> page, @Param("q") Map<String, String> query);

    @Select("""
            SELECT COALESCE(AVG(COALESCE(quota.cost, 0)), 0) AS avgCost,
                   COALESCE(SUM(quota.recog_used), 0) AS recog,
                   COALESCE(SUM(quota.asr_used), 0) AS asr,
                   COALESCE(SUM(quota.recipe_used), 0) AS recipe,
                   COALESCE(SUM(COALESCE(quota.recog_limit, #{recogLimit}) +
                                COALESCE(quota.asr_limit, #{asrLimit}) +
                                COALESCE(quota.recipe_limit, #{recipeLimit})), 0) AS totalLimit
            FROM ome_cloud_quota quota
            JOIN ome_home home ON home.id = quota.home_id AND home.deleted = 0
            WHERE quota.deleted = 0 AND quota.period = #{period}
            """)
    Map<String, Object> dashboardTotals(@Param("period") String period, @Param("recogLimit") int recogLimit,
                                        @Param("asrLimit") int asrLimit, @Param("recipeLimit") int recipeLimit);

    /** 当前自然月（yyyy-MM） */
    static String currentPeriod() {
        return YearMonth.now().toString();
    }

    default List<OmeCloudQuotaDO> selectListByHomeIdsAndPeriod(Collection<Long> homeIds, String period) {
        return selectList(new LambdaQueryWrapperX<OmeCloudQuotaDO>()
                .inIfPresent(OmeCloudQuotaDO::getHomeId, homeIds)
                .eq(OmeCloudQuotaDO::getPeriod, period));
    }

    default OmeCloudQuotaDO selectCurrentByHomeId(Long homeId) {
        return selectByHomeIdAndPeriod(homeId, currentPeriod());
    }

    default OmeCloudQuotaDO selectLatestByHomeId(Long homeId) {
        return selectOne(new LambdaQueryWrapperX<OmeCloudQuotaDO>()
                .eq(OmeCloudQuotaDO::getHomeId, homeId)
                .orderByDesc(OmeCloudQuotaDO::getPeriod)
                .last("LIMIT 1"));
    }

    default OmeCloudQuotaDO selectByHomeIdAndPeriod(Long homeId, String period) {
        return selectOne(new LambdaQueryWrapperX<OmeCloudQuotaDO>()
                .eq(OmeCloudQuotaDO::getHomeId, homeId)
                .eq(OmeCloudQuotaDO::getPeriod, period));
    }

    /**
     * 数据库层原子扣减：只有未降级且 used 小于 limit 时才自增，避免多线程/多实例并发穿透。
     *
     * @param usedColumn  已用次数字段（仅由服务层内部常量传入）
     * @param limitColumn 配额上限字段（仅由服务层内部常量传入）
     * @return 1 表示扣减成功，0 表示已达上限或已降级
     */
    default int incrementUsedIfBelowLimit(Long id, String usedColumn, String limitColumn, int defaultLimit) {
        return update(null, new LambdaUpdateWrapper<OmeCloudQuotaDO>()
                .eq(OmeCloudQuotaDO::getId, id)
                .eq(OmeCloudQuotaDO::getDegrade, false)
                .apply("COALESCE(" + usedColumn + ", 0) < COALESCE(" + limitColumn + ", {0})", defaultLimit)
                .setSql(usedColumn + " = COALESCE(" + usedColumn + ", 0) + 1"));
    }
}
