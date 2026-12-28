-- 记录每次 vision observe 抽出的 5 张 JPEG（媒体资产 media_type=vision_frame）。
-- 可空：只对 vision_frame 类型使用。
ALTER TABLE `ome_media_asset`
    ADD COLUMN `candidate_id` bigint NULL DEFAULT NULL COMMENT '视觉会话候选编号（vision_frame 使用）' AFTER `session_id`,
    ADD COLUMN `frame_index` int NULL DEFAULT NULL COMMENT '抽帧序号 1-5（vision_frame 使用）' AFTER `candidate_id`,
    ADD COLUMN `url` varchar(512) NULL DEFAULT NULL COMMENT '可访问地址（FileService 返回）' AFTER `oss_key`;
