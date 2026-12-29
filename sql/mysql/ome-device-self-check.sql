-- 设备智能检测记录：保存每次“智能检测”的综合结果与明细，供设备页展示上次检测结论
CREATE TABLE IF NOT EXISTS `ome_device_self_check` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `device_id` bigint NOT NULL COMMENT '设备编号',
  `overall` varchar(16) NOT NULL COMMENT '综合结果：ok / warn / fail',
  `pass_count` int NOT NULL DEFAULT 0 COMMENT '正常项数',
  `warn_count` int NOT NULL DEFAULT 0 COMMENT '关注项数',
  `fail_count` int NOT NULL DEFAULT 0 COMMENT '异常项数',
  `summary` varchar(255) NULL DEFAULT NULL COMMENT '综合结论',
  `items_json` json NULL COMMENT '检测项明细',
  `creator` varchar(64) NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_device_id` (`device_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='设备智能检测记录';
