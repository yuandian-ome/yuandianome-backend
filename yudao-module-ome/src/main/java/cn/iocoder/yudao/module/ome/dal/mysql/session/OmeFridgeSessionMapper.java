package cn.iocoder.yudao.module.ome.dal.mysql.session;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.session.OmeFridgeSessionDO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Map;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

@Mapper
public interface OmeFridgeSessionMapper extends BaseMapperX<OmeFridgeSessionDO> {

    String OWNER = "COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''), "
            + "NULLIF(TRIM(usr.mobile), ''), '未绑定')";
    String LINKS = """
            LEFT JOIN ome_device dev ON dev.id = fs.device_id AND dev.deleted = 0
            LEFT JOIN ome_home home ON home.id = fs.home_id AND home.deleted = 0
            LEFT JOIN member_user usr ON usr.id = home.owner_user_id AND usr.deleted = 0
            """;

    @Select("""
            <script>
            SELECT * FROM (
                SELECT fs.*, dev.sn AS deviceSn,
            """ + OWNER + """
                        AS ownerName,
                       CASE fs.status WHEN 'CAPTURING' THEN '采集中' WHEN 'UPLOADING' THEN '上传中'
                            WHEN 'PROCESSING' THEN '处理中' WHEN 'DONE' THEN '已完成'
                            WHEN 'UPLOAD_TIMEOUT' THEN '上传超时' WHEN 'FAILED' THEN '失败'
                            ELSE fs.status END AS displayStatus,
                       CASE fs.media_status WHEN 'uploading' THEN '直传对象存储'
                            WHEN 'deleted' THEN '识别后已删除' WHEN 'uploaded' THEN '已上传'
                            WHEN 'none' THEN '未上传' ELSE fs.media_status END AS displayMedia
                FROM ome_fridge_session fs
            """ + LINKS + """
                WHERE fs.deleted = 0
            ) session_view
            <where>
                <if test="q.id != null">AND INSTR(session_no, #{q.id}) > 0</if>
                <if test="q.user != null">AND INSTR(ownerName, #{q.user}) > 0</if>
                <if test="q.device != null">AND INSTR(deviceSn, #{q.device}) > 0</if>
                <if test="q.status != null and q.status != 'all'">AND displayStatus = #{q.status}</if>
                <if test="q.media != null and q.media != 'all'">AND displayMedia = #{q.media}</if>
                <if test="q.keyword != null">
                    AND (INSTR(session_no, #{q.keyword}) > 0 OR INSTR(ownerName, #{q.keyword}) > 0
                         OR INSTR(deviceSn, #{q.keyword}) > 0 OR INSTR(displayStatus, #{q.keyword}) > 0)
                </if>
            </where>
            ORDER BY id DESC
            </script>
            """)
    List<OmeFridgeSessionDO> sessionPage(Page<OmeFridgeSessionDO> page, @Param("q") Map<String, String> query);

    @Select("""
            <script>
            SELECT asset.id, asset.candidate_id AS candidateId, asset.frame_index AS frameIndex,
                   asset.url, asset.size, fs.session_no AS sessionNo, COALESCE(dev.sn, '') AS device,
                   COALESCE(DATE_FORMAT(fs.opened_at, '%Y-%m-%d %H:%i'), '—') AS openedAt,
            """ + OWNER + """
                   AS ownerName
            FROM ome_media_asset asset
            JOIN ome_fridge_session fs ON fs.id = asset.session_id AND fs.deleted = 0
            """ + LINKS + """
            WHERE asset.deleted = 0 AND asset.media_type = 'vision_frame' AND asset.status = 'uploaded'
            <if test="keyword != null">
                AND (INSTR(fs.session_no, #{keyword}) > 0 OR INSTR(dev.sn, #{keyword}) > 0
                     OR INSTR(asset.frame_index, #{keyword}) > 0 OR INSTR(asset.candidate_id, #{keyword}) > 0
                     OR INSTR(""" + OWNER + """
                              , #{keyword}) > 0)
            </if>
            ORDER BY asset.id DESC
            </script>
            """)
    List<Map<String, Object>> framePage(Page<Map<String, Object>> page, @Param("keyword") String keyword);

    @Select("""
            <script>
            SELECT device_id, MAX(opened_at) AS opened_at FROM ome_fridge_session
            WHERE deleted = 0 AND device_id IN
            <foreach collection="ids" item="deviceId" open="(" separator="," close=")">#{deviceId}</foreach>
            GROUP BY device_id
            </script>
            """)
    List<OmeFridgeSessionDO> latestOpenedByDevice(@Param("ids") Collection<Long> ids);

    default OmeFridgeSessionDO selectBySessionNo(String sessionNo) {
        return selectOne(OmeFridgeSessionDO::getSessionNo, sessionNo);
    }

    default List<OmeFridgeSessionDO> selectListBySessionNos(Collection<String> sessionNos) {
        if (sessionNos == null || sessionNos.isEmpty()) {
            return Collections.emptyList();
        }
        return selectList(new LambdaQueryWrapperX<OmeFridgeSessionDO>()
                .in(OmeFridgeSessionDO::getSessionNo, sessionNos));
    }

    default OmeFridgeSessionDO selectByDeviceIdAndRequestId(Long deviceId, String requestId) {
        if (deviceId == null || requestId == null || requestId.isBlank()) {
            return null;
        }
        return selectOne(new LambdaQueryWrapperX<OmeFridgeSessionDO>()
                .eq(OmeFridgeSessionDO::getDeviceId, deviceId)
                .eq(OmeFridgeSessionDO::getRequestId, requestId)
                .last("LIMIT 1"));
    }

    default OmeFridgeSessionDO selectLatestByHomeId(Long homeId) {
        return selectOne(new LambdaQueryWrapperX<OmeFridgeSessionDO>()
                .eq(OmeFridgeSessionDO::getHomeId, homeId)
                .orderByDesc(OmeFridgeSessionDO::getId)
                .last("LIMIT 1"));
    }

    default OmeFridgeSessionDO selectLatestOpenByDeviceId(Long deviceId) {
        return selectOne(new LambdaQueryWrapperX<OmeFridgeSessionDO>()
                .eq(OmeFridgeSessionDO::getDeviceId, deviceId)
                .isNull(OmeFridgeSessionDO::getClosedAt)
                .orderByDesc(OmeFridgeSessionDO::getId)
                .last("LIMIT 1"));
    }

    default OmeFridgeSessionDO selectLatestByDeviceId(Long deviceId) {
        return selectOne(new LambdaQueryWrapperX<OmeFridgeSessionDO>()
                .eq(OmeFridgeSessionDO::getDeviceId, deviceId)
                .orderByDesc(OmeFridgeSessionDO::getOpenedAt)
                .orderByDesc(OmeFridgeSessionDO::getId)
                .last("LIMIT 1"));
    }

    default List<OmeFridgeSessionDO> selectListByHomeIdBetween(Long homeId, LocalDateTime start, LocalDateTime endExclusive) {
        return selectList(new LambdaQueryWrapperX<OmeFridgeSessionDO>()
                .eq(OmeFridgeSessionDO::getHomeId, homeId)
                .ge(OmeFridgeSessionDO::getOpenedAt, start)
                .lt(OmeFridgeSessionDO::getOpenedAt, endExclusive)
                .orderByDesc(OmeFridgeSessionDO::getId));
    }

    /**
     * 回看列表按 (opened_at DESC, id DESC) 的 keyset 游标查询用户设备开门会话。
     */
    default List<OmeFridgeSessionDO> selectReplaySessions(Collection<Long> deviceIds,
                                                          LocalDateTime from, LocalDateTime to,
                                                          LocalDateTime cursorOpenedAt, Long cursorId,
                                                          int limit) {
        if (deviceIds == null || deviceIds.isEmpty()) {
            return Collections.emptyList();
        }
        LambdaQueryWrapperX<OmeFridgeSessionDO> query = new LambdaQueryWrapperX<OmeFridgeSessionDO>()
                .in(OmeFridgeSessionDO::getDeviceId, deviceIds);
        if (from != null) {
            query.ge(OmeFridgeSessionDO::getOpenedAt, from);
        }
        if (to != null) {
            query.lt(OmeFridgeSessionDO::getOpenedAt, to);
        }
        if (cursorOpenedAt != null && cursorId != null) {
            query.and(wrapper -> wrapper
                    .lt(OmeFridgeSessionDO::getOpenedAt, cursorOpenedAt)
                    .or(inner -> inner
                            .eq(OmeFridgeSessionDO::getOpenedAt, cursorOpenedAt)
                            .lt(OmeFridgeSessionDO::getId, cursorId)));
        }
        query.orderByDesc(OmeFridgeSessionDO::getOpenedAt)
                .orderByDesc(OmeFridgeSessionDO::getId)
                .last("LIMIT " + Math.max(1, Math.min(limit, 200)));
        return selectList(query);
    }
}
