-- 元点 Ome 重构 v11：每设备独立接入密钥
-- 适用：已执行 ome.sql 及历史重构脚本的存量库
--
-- 口径：
--   1. ome_device 增加 device_secret_hash / device_secret_updated_at；
--   2. 已配置 device_secret_hash 的设备只接受独立密钥，不再接受共享 X-Ome-Device-Secret；
--   3. 未配置独立密钥的旧设备/模拟设备可在 ome.device.allow-shared-secret-fallback=true 时继续使用共享密钥。

SET NAMES utf8mb4;

ALTER TABLE `ome_device`
  ADD COLUMN `device_secret_hash` varchar(128) NULL DEFAULT NULL COMMENT '每设备接入密钥 SHA-256 哈希；为空时回退共享密钥' AFTER `cert_fingerprint`,
  ADD COLUMN `device_secret_updated_at` datetime NULL DEFAULT NULL COMMENT '设备接入密钥最近签发/重置时间' AFTER `device_secret_hash`;
