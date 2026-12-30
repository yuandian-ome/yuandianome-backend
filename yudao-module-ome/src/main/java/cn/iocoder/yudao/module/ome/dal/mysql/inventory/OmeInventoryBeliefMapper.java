package cn.iocoder.yudao.module.ome.dal.mysql.inventory;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.inventory.OmeInventoryBeliefDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import java.util.Map;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface OmeInventoryBeliefMapper extends BaseMapperX<OmeInventoryBeliefDO> {

    @Select("""
            <script>
            SELECT * FROM (
                SELECT rec.id AS sortId, COALESCE(home.name, '') AS homeName, home.owner_user_id AS userId,
                       COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''),
                                NULLIF(TRIM(usr.mobile), ''), '未绑定') AS ownerName, rec.name, rec.category, rec.confidence AS conf,
                       rec.quantity_min AS qtyMin, rec.quantity_max AS qtyMax, rec.unit,
                       CASE rec.zone WHEN 'cold_back' THEN '冷藏后区' WHEN 'freezer' THEN '冷冻区' ELSE '冷藏前区' END AS zone,
                       CASE rec.status WHEN 'pending_confirm' THEN '待确认' ELSE '有效' END AS status,
                       CASE rec.source WHEN 'voice' THEN '语音确认' WHEN 'user' THEN '用户补录'
                            WHEN 'order_delivery' THEN '到货核销' ELSE '视觉识别' END AS source,
                       COALESCE(DATE_FORMAT(rec.added_at, '%Y-%m-%d %H:%i'), '—') AS added,
                       COALESCE(DATE_FORMAT(rec.expire_at, '%m-%d'), '待确认') AS expire,
                       COALESCE(DATE_FORMAT(rec.last_seen_at, '%Y-%m-%d %H:%i'), '—') AS lastSeen,
                       COALESCE(fs.session_no, '—') AS sessionNo
                FROM ome_inventory_belief rec
                LEFT JOIN ome_fridge_session fs ON fs.id = rec.last_seen_session_id AND fs.deleted = 0
                LEFT JOIN ome_home home ON home.id = rec.home_id AND home.deleted = 0
                LEFT JOIN member_user usr ON usr.id = home.owner_user_id AND usr.deleted = 0
                WHERE rec.deleted = 0
            ) admin_view
            <where>
                <if test="q.home != null">AND INSTR(homeName, #{q.home}) > 0</if>
                <if test="q.user != null">AND INSTR(ownerName, #{q.user}) > 0</if>
                <if test="q.name != null">AND INSTR(name, #{q.name}) > 0</if>
                <if test="q.category != null">AND INSTR(category, #{q.category}) > 0</if>
                <if test="q.zone != null and q.zone != 'all'">AND zone = #{q.zone}</if>
                <if test="q.status != null and q.status != 'all'">AND status = #{q.status}</if>
                <if test="q.source != null and q.source != 'all'">AND source = #{q.source}</if>
                <if test="q.keyword != null">
                    AND (INSTR(homeName, #{q.keyword}) > 0
                         OR INSTR(ownerName, #{q.keyword}) > 0
                         OR INSTR(name, #{q.keyword}) > 0
                         OR INSTR(category, #{q.keyword}) > 0
                         OR INSTR(zone, #{q.keyword}) > 0
                         OR INSTR(status, #{q.keyword}) > 0
                         OR INSTR(source, #{q.keyword}) > 0)
                </if>
            </where>
            ORDER BY sortId DESC
            </script>
            """)
    List<Map<String, Object>> adminPage(Page<Map<String, Object>> page, @Param("q") Map<String, String> query);

    default List<OmeInventoryBeliefDO> selectListByHomeId(Long homeId, String filter) {
        LambdaQueryWrapperX<OmeInventoryBeliefDO> wrapper = new LambdaQueryWrapperX<OmeInventoryBeliefDO>()
                .eq(OmeInventoryBeliefDO::getHomeId, homeId)
                .orderByDesc(OmeInventoryBeliefDO::getId);
        wrapper.in(OmeInventoryBeliefDO::getStatus, "active", "pending_confirm");
        if ("pending".equals(filter)) {
            wrapper.eq(OmeInventoryBeliefDO::getStatus, "pending_confirm");
        } else if ("expiring".equals(filter)) {
            wrapper.le(OmeInventoryBeliefDO::getExpireAt, LocalDateTime.now().plusDays(2));
        }
        return selectList(wrapper);
    }

    default OmeInventoryBeliefDO selectActiveByHomeIdAndName(Long homeId, String name) {
        LambdaQueryWrapperX<OmeInventoryBeliefDO> wrapper = new LambdaQueryWrapperX<OmeInventoryBeliefDO>()
                .eq(OmeInventoryBeliefDO::getHomeId, homeId)
                .eq(OmeInventoryBeliefDO::getName, name)
                .orderByDesc(OmeInventoryBeliefDO::getId)
                .last("LIMIT 1");
        wrapper.in(OmeInventoryBeliefDO::getStatus, "active", "pending_confirm");
        return selectOne(wrapper);
    }
}
