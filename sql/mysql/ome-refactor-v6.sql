-- 元点 Ome 食材购买确认 v6：决策后先询问用户，同意后仅把食材加入购物车，不自动下单
-- 适用：已执行 ome.sql 及历史迁移脚本的存量库
SET NAMES utf8mb4;

DROP TABLE IF EXISTS `ome_purchase_confirm`;
CREATE TABLE `ome_purchase_confirm` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '编号',
  `user_id` bigint NOT NULL COMMENT '发起账号编号',
  `home_id` bigint NOT NULL COMMENT '家庭编号',
  `items_json` varchar(512) NOT NULL COMMENT '待加入购物车的食材列表（JSON 数组）',
  `source` varchar(32) NOT NULL DEFAULT 'dish' COMMENT '来源：dish / voice / user',
  `status` varchar(16) NOT NULL DEFAULT 'pending' COMMENT 'pending / confirmed / cancelled / expired',
  `confirmed_at` datetime NULL DEFAULT NULL COMMENT '确认时间',
  `creator` varchar(64) NULL DEFAULT '' COMMENT '创建者',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updater` varchar(64) NULL DEFAULT '' COMMENT '更新者',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `deleted` bit(1) NOT NULL DEFAULT b'0' COMMENT '是否删除',
  `tenant_id` bigint NOT NULL DEFAULT 0 COMMENT '租户编号',
  PRIMARY KEY (`id`),
  KEY `idx_user_home_status` (`user_id`, `home_id`, `status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='食材购买确认';
