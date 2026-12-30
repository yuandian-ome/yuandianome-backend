package cn.iocoder.yudao.module.ome.dal.mysql.device;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.framework.mybatis.core.query.LambdaQueryWrapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.device.OmeInstallCheckDO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Map;
import java.util.List;

@Mapper
public interface OmeInstallCheckMapper extends BaseMapperX<OmeInstallCheckDO> {

    @Select("""
            <script>
            SELECT * FROM (
                SELECT rec.id AS sortId, CONCAT('IC-', rec.id) AS id, COALESCE(dev.sn, '') AS device,
                       COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''),
                                NULLIF(TRIM(usr.mobile), ''), '未绑定') AS ownerName,
                       COALESCE(dev.user_id, home.owner_user_id) AS userId,
                       rec.camera_ok AS camera, rec.tof_ok AS tof, rec.mic_ok AS mic,
                       rec.speaker_ok AS speaker, rec.network_ok AS network, COALESCE(rec.note, '') AS note,
                       CASE WHEN rec.result IS NULL THEN IF(rec.camera_ok, '通过', '未通过')
                            WHEN rec.result = 'pass' THEN '通过' WHEN rec.result = 'fail' THEN '未通过'
                            WHEN rec.result = 'recheck' THEN '需复检' ELSE rec.result END AS result,
                       DATE_FORMAT(rec.create_time, '%Y-%m-%d %H:%i') AS created
                FROM ome_install_check rec
                LEFT JOIN ome_device dev ON dev.id = rec.device_id AND dev.deleted = 0
                LEFT JOIN ome_home home ON home.id = dev.home_id AND home.deleted = 0
                LEFT JOIN member_user usr ON usr.id = home.owner_user_id AND usr.deleted = 0
                WHERE rec.deleted = 0
            ) records_view
            <where>
                <if test="q.user != null">AND INSTR(ownerName, #{q.user}) > 0</if>
                <if test="q.device != null">AND INSTR(device, #{q.device}) > 0</if>
                <if test="q.check != null and q.check != 'all'">AND result = #{q.check}</if>
                <if test="q.keyword != null">
                    AND (INSTR(ownerName, #{q.keyword}) > 0 OR INSTR(device, #{q.keyword}) > 0
                         OR INSTR(id, #{q.keyword}) > 0 OR INSTR(result, #{q.keyword}) > 0)
                </if>
            </where>
            ORDER BY sortId DESC
            </script>
            """)
    List<Map<String, Object>> adminPage(Page<Map<String, Object>> page, @Param("q") Map<String, String> query);

    default OmeInstallCheckDO selectLatestByDeviceId(Long deviceId) {
        return selectOne(new LambdaQueryWrapperX<OmeInstallCheckDO>()
                .eq(OmeInstallCheckDO::getDeviceId, deviceId)
                .orderByDesc(OmeInstallCheckDO::getId)
                .last("LIMIT 1"));
    }
}
