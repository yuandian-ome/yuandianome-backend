package cn.iocoder.yudao.module.ome.dal.mysql.ops;

import cn.iocoder.yudao.framework.mybatis.core.mapper.BaseMapperX;
import cn.iocoder.yudao.module.ome.dal.dataobject.ops.OmePipelineJobDO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface OmePipelineJobMapper extends BaseMapperX<OmePipelineJobDO> {

    @Select("""
            SELECT COUNT(CASE WHEN status IN ('queued', 'processing') THEN 1 END) AS queueSize,
                   COUNT(CASE WHEN status = 'retry' THEN 1 END) AS retries,
                   AVG(CASE WHEN duration_ms > 0 THEN duration_ms END) AS avgMs
            FROM ome_pipeline_job WHERE deleted = 0
            """)
    Map<String, Object> summary();

    @Select("""
            <script>
            SELECT * FROM (
                SELECT task.id AS sortId, task.job_no AS id, task.session_no AS sessionNo,
                       CASE task.stage WHEN 'wait_retry' THEN '等待重试'
                            WHEN 'media_upload' THEN '等待媒体上传'
                            WHEN 'format_check' THEN '格式校验'
                            WHEN 'frame_extract' THEN '抽帧'
                            WHEN 'detect' THEN '目标检测'
                            WHEN 'classify' THEN '分类与包装识别'
                            WHEN 'frame_fusion' THEN '跨帧融合'
                            WHEN 'state_diff' THEN '状态对比'
                            ELSE COALESCE(task.stage, '') END AS stage,
                       CASE task.status WHEN 'queued' THEN '排队中'
                            WHEN 'processing' THEN '处理中'
                            WHEN 'done' THEN '已完成'
                            WHEN 'retry' THEN '失败待重试'
                            WHEN 'failed' THEN '失败'
                            ELSE COALESCE(task.status, '') END AS status,
                       COALESCE(NULLIF(TRIM(task.model_version), ''), '—') AS model,
                       task.duration_ms AS durationMs,
                       DATE_FORMAT(task.create_time, '%Y-%m-%d %H:%i') AS created,
                       COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''),
                                NULLIF(TRIM(usr.mobile), ''), '未绑定') AS ownerName, home.owner_user_id AS userId
                FROM ome_pipeline_job task
                LEFT JOIN ome_fridge_session fs ON fs.id = task.session_id AND fs.deleted = 0
                LEFT JOIN ome_home home ON home.id = fs.home_id AND home.deleted = 0
                LEFT JOIN member_user usr ON usr.id = home.owner_user_id AND usr.deleted = 0
                WHERE task.deleted = 0
            ) task_view
            <where>
                <if test="q.user != null">AND INSTR(ownerName, #{q.user}) > 0</if>
                <if test="q.id != null">AND INSTR(id, #{q.id}) > 0</if>
                <if test="q.session != null">AND INSTR(sessionNo, #{q.session}) > 0</if>
                <if test="q.status != null and q.status != 'all'">AND status = #{q.status}</if>
                <if test="q.keyword != null">
                    AND (INSTR(id, #{q.keyword}) > 0 OR INSTR(sessionNo, #{q.keyword}) > 0
                         OR INSTR(ownerName, #{q.keyword}) > 0 OR INSTR(stage, #{q.keyword}) > 0
                         OR INSTR(status, #{q.keyword}) > 0)
                </if>
            </where>
            ORDER BY sortId DESC
            </script>
            """)
    List<Map<String, Object>> jobsPage(Page<Map<String, Object>> page, @Param("q") Map<String, String> query);

    @Select("""
            <script>
            SELECT * FROM (
                SELECT task.id AS sortId, task.dlq_no AS id, task.session_no AS sessionNo,
                       task.reason, task.retry_count AS retry,
                       DATE_FORMAT(task.create_time, '%Y-%m-%d %H:%i') AS created,
                       COALESCE(NULLIF(TRIM(usr.name), ''), NULLIF(TRIM(usr.nickname), ''),
                                NULLIF(TRIM(usr.mobile), ''), '未绑定') AS ownerName, home.owner_user_id AS userId
                FROM ome_pipeline_dlq task
                LEFT JOIN ome_fridge_session fs ON fs.id = task.session_id AND fs.deleted = 0
                LEFT JOIN ome_home home ON home.id = fs.home_id AND home.deleted = 0
                LEFT JOIN member_user usr ON usr.id = home.owner_user_id AND usr.deleted = 0
                WHERE task.deleted = 0
            ) task_view
            <where>
                <if test="q.user != null">AND INSTR(ownerName, #{q.user}) > 0</if>
            </where>
            ORDER BY sortId DESC
            </script>
            """)
    List<Map<String, Object>> deadPage(Page<Map<String, Object>> page, @Param("q") Map<String, String> query);

    default OmePipelineJobDO selectByJobNo(String jobNo) {
        return selectOne(OmePipelineJobDO::getJobNo, jobNo);
    }
}
