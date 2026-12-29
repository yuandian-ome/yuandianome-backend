-- 语音交互记录补充家庭归属：消息页按家庭切换查看对应设备与小程序的对话
ALTER TABLE `ome_voice_interaction`
  ADD COLUMN `home_id` bigint NULL DEFAULT NULL COMMENT '家庭编号' AFTER `id`,
  ADD INDEX `idx_home_id` (`home_id`);

-- 历史设备语音：按 device_id 回填所属家庭
UPDATE `ome_voice_interaction` v
JOIN `ome_device` d ON d.`id` = v.`device_id`
SET v.`home_id` = d.`home_id`
WHERE v.`home_id` IS NULL AND v.`device_id` IS NOT NULL;

-- 历史小程序文字/语音提问：回填到该账号最早加入的家庭
UPDATE `ome_voice_interaction` v
JOIN (
  SELECT hm.`user_id`, MIN(hm.`home_id`) AS `home_id`
  FROM `ome_home_member` hm
  WHERE hm.`deleted` = b'0'
  GROUP BY hm.`user_id`
) h ON h.`user_id` = v.`user_id`
SET v.`home_id` = h.`home_id`
WHERE v.`home_id` IS NULL AND v.`device_id` IS NULL AND v.`user_id` IS NOT NULL;
