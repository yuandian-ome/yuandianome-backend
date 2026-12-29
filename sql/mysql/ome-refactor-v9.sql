-- 元点 Ome 重构 v9：设备设置新增喇叭音量
-- 适用：已执行 ome.sql 及后续重构脚本的存量库

SET NAMES utf8mb4;

ALTER TABLE `ome_device_setting`
  ADD COLUMN `speaker_volume` int NOT NULL DEFAULT 60 COMMENT '喇叭音量（0-100）' AFTER `broadcast`;
