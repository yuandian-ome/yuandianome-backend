package cn.iocoder.yudao.module.ome.dal.mysql.device;

import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.controller.admin.device.vo.OmeDevicePageReqVO;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeDeviceDO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.Map;

import java.util.Collection;
import java.util.List;

@Mapper
public interface OmeDeviceMapper extends BaseMapperX<OmeDeviceDO> {

    @Select("""
            <script>
            SELECT * FROM (
                SELECT dev.*, COALESCE(NULLIF(TRIM(dev.sn), ''), CAST(dev.id AS CHAR)) AS serialLabel,
                       COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''),
                                NULLIF(TRIM(usr.mobile), ''), '未绑定') AS accountName,
                       COALESCE(h.city, '') AS cityLabel, COALESCE(NULLIF(TRIM(dev.firmware), ''), '—') AS versionLabel,
                       CASE WHEN sh.online = 1 AND (sh.last_heartbeat_at IS NULL OR sh.last_heartbeat_at > #{cutoff})
                            THEN 'online' ELSE 'offline' END AS onlineLabel,
                       CASE WHEN sh.id IS NULL OR sh.install_status = 'pending' THEN '待检测'
                            WHEN sh.install_status = 'ok' THEN '已通过' WHEN sh.install_status = 'fail' THEN '未通过'
                            ELSE '需复检' END AS installLabel,
                       CASE WHEN sh.power_source = 'battery' THEN '电池供电' ELSE 'USB 常供电' END AS powerLabel
                FROM ome_device dev
                LEFT JOIN ome_device_shadow sh ON sh.device_id = dev.id AND sh.deleted = 0
                LEFT JOIN ome_home h ON h.id = dev.home_id AND h.deleted = 0
                LEFT JOIN member_user usr ON usr.deleted = 0 AND usr.id =
                <choose>
                    <when test="shadow">h.owner_user_id</when>
                    <otherwise>COALESCE(dev.user_id, h.owner_user_id)</otherwise>
                </choose>
                WHERE dev.deleted = 0
            ) device_view
            <where>
                <if test="q.user != null">AND INSTR(accountName, #{q.user}) > 0</if>
                <if test="q.online != null and q.online != 'all'">AND onlineLabel = #{q.online}</if>
                <if test="q.firmware != null and q.firmware != 'all'">AND versionLabel = #{q.firmware}</if>
                <if test="q.excludeFirmware != null">AND versionLabel != #{q.excludeFirmware}</if>
                <if test="q.device != null">AND INSTR(serialLabel, #{q.device}) > 0</if>
                <if test="q.id != null">AND INSTR(serialLabel, #{q.id}) > 0</if>
                <if test="q.name != null">AND INSTR(name, #{q.name}) > 0</if>
                <if test="q.city != null and q.city != 'all'">AND cityLabel = #{q.city}</if>
                <if test="q.install != null and q.install != 'all'">AND installLabel = #{q.install}</if>
                <if test="q.power != null and q.power != 'all'">AND powerLabel = #{q.power}</if>
                <if test="q.alert == 'yes' or q.alert == 'no'">
                    AND <if test="q.alert == 'no'">NOT</if> EXISTS (
                        SELECT 1 FROM ome_alert_event ae WHERE ae.device_id = device_view.id AND ae.deleted = 0
                        AND (ae.status IS NULL OR ae.status NOT IN ('closed', '已关闭')))
                </if>
                <if test="q.keyword != null">
                    AND (INSTR(serialLabel, #{q.keyword}) > 0 OR INSTR(accountName, #{q.keyword}) > 0
                    <choose>
                        <when test="shadow">OR INSTR(installLabel, #{q.keyword}) > 0 OR INSTR(powerLabel, #{q.keyword}) > 0</when>
                        <when test="q.ota != null">OR INSTR(name, #{q.keyword}) > 0 OR INSTR(versionLabel, #{q.keyword}) > 0</when>
                        <otherwise>OR INSTR(name, #{q.keyword}) > 0 OR INSTR(cityLabel, #{q.keyword}) > 0</otherwise>
                    </choose>
                    )
                </if>
            </where>
            ORDER BY id DESC
            </script>
            """)
    List<OmeDeviceDO> adminPage(Page<OmeDeviceDO> page, @Param("q") Map<String, String> query,
                                @Param("cutoff") LocalDateTime cutoff, @Param("shadow") boolean shadow);

    @Select("""
            SELECT COUNT(DISTINCT dev.id) AS deviceTotal,
                   COUNT(DISTINCT CASE WHEN sh.online = 1 AND (sh.last_heartbeat_at IS NULL
                        OR sh.last_heartbeat_at > #{cutoff}) THEN dev.id END) AS onlineDevices,
                   COUNT(DISTINCT CASE WHEN COALESCE(NULLIF(TRIM(dev.status), ''), 'bound') = 'bound'
                        THEN dev.id END) AS boundDevices,
                   COUNT(DISTINCT CASE WHEN COALESCE(NULLIF(TRIM(dev.status), ''), 'bound') = 'bound'
                        THEN dev.home_id END) AS activeHomes
            FROM ome_device dev
            LEFT JOIN ome_device_shadow sh ON sh.device_id = dev.id AND sh.deleted = 0
            WHERE dev.deleted = 0
            """)
    Map<String, Object> dashboardTotals(@Param("cutoff") LocalDateTime cutoff);

    default PageResult<OmeDeviceDO> selectPage(OmeDevicePageReqVO reqVO) {
        return selectPage(reqVO, new LambdaQueryWrapperX<OmeDeviceDO>()
                .likeIfPresent(OmeDeviceDO::getName, reqVO.getName())
                .eqIfPresent(OmeDeviceDO::getHomeId, reqVO.getHomeId())
                .eqIfPresent(OmeDeviceDO::getKind, reqVO.getKind())
                .orderByDesc(OmeDeviceDO::getId));
    }

    default List<OmeDeviceDO> selectListByHomeIds(Collection<Long> homeIds) {
        return selectList(new LambdaQueryWrapperX<OmeDeviceDO>()
                .inIfPresent(OmeDeviceDO::getHomeId, homeIds)
                .eq(OmeDeviceDO::getStatus, "bound")
                .ne(OmeDeviceDO::getKind, "camera")
                .orderByDesc(OmeDeviceDO::getId));
    }

    default List<OmeDeviceDO> selectListByHomeId(Long homeId) {
        return selectList(new LambdaQueryWrapperX<OmeDeviceDO>()
                .eq(OmeDeviceDO::getHomeId, homeId)
                .eq(OmeDeviceDO::getStatus, "bound"));
    }

    default OmeDeviceDO selectBySn(String sn) {
        return selectOne(OmeDeviceDO::getSn, sn);
    }

    default OmeDeviceDO selectBoundBySn(String sn) {
        return selectOne(new LambdaQueryWrapperX<OmeDeviceDO>()
                .eq(OmeDeviceDO::getSn, sn)
                .eq(OmeDeviceDO::getStatus, "bound"));
    }

    /**
     * 查询已绑定且序列号以指定前缀开头的设备（用于调试环境模拟设备保活）
     */
    default List<OmeDeviceDO> selectBoundListBySnPrefix(String snPrefix) {
        return selectList(new LambdaQueryWrapperX<OmeDeviceDO>()
                .likeRightIfPresent(OmeDeviceDO::getSn, snPrefix)
                .eq(OmeDeviceDO::getStatus, "bound"));
    }

}
