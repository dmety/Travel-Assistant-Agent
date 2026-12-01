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
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY,
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `payload` JSON NOT NULL,
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 行程
CREATE TABLE IF NOT EXISTS `travel_itineraries` (
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY,
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `payload` JSON NOT NULL,
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 邀请
CREATE TABLE IF NOT EXISTS `travel_invitations` (
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY,
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `payload` JSON NOT NULL,
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 留言
CREATE TABLE IF NOT EXISTS `travel_comments` (
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY,
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `payload` JSON NOT NULL,
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 修改记录
CREATE TABLE IF NOT EXISTS `travel_changelog` (
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY,
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `payload` JSON NOT NULL,
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 候选项
CREATE TABLE IF NOT EXISTS `travel_candidates` (
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY,
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `payload` JSON NOT NULL,
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 选票
CREATE TABLE IF NOT EXISTS `travel_votes` (
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY,
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `payload` JSON NOT NULL,
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`),
  UNIQUE KEY `uq_vote` (`ref_id`, `actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 沙箱演示订单
CREATE TABLE IF NOT EXISTS `travel_demo_ticket_orders` (
  `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY,
  `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin,
  `payload` JSON NOT NULL,
  INDEX `ix_scope` (`scope_id`),
  INDEX `ix_actor` (`actor`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 一次性 JSON 导入完成标记：初始状态必须为空，由导入逻辑成功后写入。
CREATE TABLE IF NOT EXISTS `travel_import_history` (
  `version` INT PRIMARY KEY
) ENGINE=InnoDB;
