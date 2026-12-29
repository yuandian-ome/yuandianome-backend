-- 元点 Ome 重构 v8：终端设备释放记录表
-- 适用：已执行 ome.sql 及后续重构脚本的存量库
--
-- 口径：
--   1. ome_device_release 记录设备被明确解绑/管理员删除/改 SN/置 unbound 或 revoked 的释放事件；
--   2. 设备心跳遇到“设备不存在”时，只有命中本表才让板端清 WiFi 回 AP。

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `ome_device_release` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `sn` varchar(64) NOT NULL COMMENT '设备序列号',
  `reason` varchar(32) NOT NULL COMMENT '释放原因：user_unbind / admin_delete_device / admin_delete_user / admin_change_sn / admin_status',
  `released_at` datetime NOT NULL COMMENT '释放时间',
  `creator` varchar(64) NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_sn` (`sn`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='终端设备释放记录';
