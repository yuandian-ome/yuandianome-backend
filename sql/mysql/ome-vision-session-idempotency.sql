-- 视觉会话：服务端生成 session_no；设备重试的 requestId 单独做幂等键。
ALTER TABLE `ome_fridge_session`
  ADD COLUMN `request_id` varchar(64) NULL COMMENT '设备 start 重试的幂等号' AFTER `session_no`,
  ADD UNIQUE KEY `uk_device_request_id` (`device_id`, `request_id`);
