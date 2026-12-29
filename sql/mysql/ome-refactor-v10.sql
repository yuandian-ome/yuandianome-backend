-- 元点 Ome 重构 v10：订单优惠与优惠券领取
-- 适用：已执行 ome.sql / ome-admin.sql 及历史重构脚本的存量库
--
-- 口径：
--   1. ome_order 记录本次订单使用的优惠券与优惠金额；
--   2. ome_coupon 增加领券活动编号、核销时间与订单编号，支持领券中心与下单核销 / 取消返还。

SET NAMES utf8mb4;

ALTER TABLE `ome_order`
  ADD COLUMN `discount_amount` decimal(10,2) NOT NULL DEFAULT 0.00 COMMENT '优惠金额' AFTER `freight`,
  ADD COLUMN `coupon_id` bigint NULL DEFAULT NULL COMMENT '使用的优惠券编号' AFTER `discount_amount`,
  ADD COLUMN `coupon_title` varchar(64) NULL DEFAULT NULL COMMENT '优惠券名称快照' AFTER `coupon_id`;

ALTER TABLE `ome_coupon`
  ADD COLUMN `template_id` varchar(64) NULL DEFAULT NULL COMMENT '领券活动编号' AFTER `user_id`,
  ADD COLUMN `used_time` datetime NULL DEFAULT NULL COMMENT '使用时间' AFTER `status`,
  ADD COLUMN `order_id` bigint NULL DEFAULT NULL COMMENT '使用的订单编号' AFTER `used_time`,
  ADD KEY `idx_user_template` (`user_id`, `template_id`);
