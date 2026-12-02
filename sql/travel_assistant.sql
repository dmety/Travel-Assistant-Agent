-- Travel Assistant: MySQL 8.0+ database initialization.
-- Run from a MySQL client: SOURCE sql/travel_assistant.sql;
-- Matches MysqlPersistenceConfiguration / JdbcRecordTable.
-- Creates missing objects only; does not alter existing tables or import user data.
-- Keep credentials, account hashes, sessions and personal itineraries out of this file.

SET NAMES utf8mb4;

CREATE DATABASE IF NOT EXISTS `travel_assistant`
  CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;
USE `travel_assistant`;

-- 账号
CREATE TABLE IF NOT EXISTS `travel_accounts` (
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '账号用户名，区分大小写，主键',
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `payload` JSON NOT NULL COMMENT '账号完整 JSON，字段结构见对应 Java 领域记录',
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='账号';

-- 行程
CREATE TABLE IF NOT EXISTS `travel_itineraries` (
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '行程聚合标识，主键',
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `payload` JSON NOT NULL COMMENT '行程聚合完整 JSON，字段结构见对应 Java 领域记录',
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='行程聚合';

-- 邀请
CREATE TABLE IF NOT EXISTS `travel_invitations` (
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '行程邀请标识，主键',
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '关联行程标识，对应 payload.itineraryId',
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `payload` JSON NOT NULL COMMENT '行程邀请完整 JSON，字段结构见对应 Java 领域记录',
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='行程邀请';

-- 留言
CREATE TABLE IF NOT EXISTS `travel_comments` (
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '行程留言标识，主键',
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '关联行程标识，对应 payload.itineraryId',
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `payload` JSON NOT NULL COMMENT '行程留言完整 JSON，字段结构见对应 Java 领域记录',
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='行程留言';

-- 修改记录
CREATE TABLE IF NOT EXISTS `travel_changelog` (
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '行程修改记录标识，主键',
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '关联行程标识，对应 payload.itineraryId',
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `payload` JSON NOT NULL COMMENT '行程修改记录完整 JSON，字段结构见对应 Java 领域记录',
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='行程修改记录';

-- 候选项
CREATE TABLE IF NOT EXISTS `travel_candidates` (
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '决策候选项标识，主键',
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '关联行程标识，对应 payload.itineraryId',
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `payload` JSON NOT NULL COMMENT '决策候选项完整 JSON，字段结构见对应 Java 领域记录',
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='决策候选项';

-- 选票
CREATE TABLE IF NOT EXISTS `travel_votes` (
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '候选投票标识，主键',
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '关联行程标识，对应 payload.itineraryId',
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '关联候选标识，对应 payload.candidateId',
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '投票用户名，对应 payload.voter',
  `payload` JSON NOT NULL COMMENT '候选投票完整 JSON，字段结构见对应 Java 领域记录',
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`),
  UNIQUE KEY `uq_vote` (`ref_id`, `actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='候选投票';

-- 沙箱演示订单
CREATE TABLE IF NOT EXISTS `travel_demo_ticket_orders` (
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '沙箱演示订单标识，主键',
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '预留字段，当前业务写入不使用',
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '订单所属用户名，对应 payload.owner',
  `payload` JSON NOT NULL COMMENT '沙箱演示订单完整 JSON，字段结构见对应 Java 领域记录',
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='沙箱演示订单';

-- 一次性 JSON 导入完成标记：初始状态必须为空，由导入逻辑成功后写入。
CREATE TABLE IF NOT EXISTS `travel_import_history` (
  `version` INT PRIMARY KEY COMMENT '一次性 JSON 导入版本；版本 1 表示已成功导入'
) ENGINE=InnoDB COMMENT='JSON 导入完成记录，不是表结构迁移版本';
