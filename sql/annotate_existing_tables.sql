-- 补充现有表及字段注释；不新增业务数据、不写入导入标记。
-- 仅用于 sql/travel_assistant.sql 对应的原始表结构；自定义库名请调整 USE。
SET NAMES utf8mb4;
USE `travel_assistant`;

ALTER TABLE `travel_accounts`
  COMMENT='账号',
  MODIFY COLUMN `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '账号用户名，区分大小写，主键',
  MODIFY COLUMN `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `payload` JSON NOT NULL COMMENT '账号完整 JSON，字段结构见对应 Java 领域记录';

ALTER TABLE `travel_itineraries`
  COMMENT='行程聚合',
  MODIFY COLUMN `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '行程聚合标识，主键',
  MODIFY COLUMN `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `payload` JSON NOT NULL COMMENT '行程聚合完整 JSON，字段结构见对应 Java 领域记录';

ALTER TABLE `travel_invitations`
  COMMENT='行程邀请',
  MODIFY COLUMN `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '行程邀请标识，主键',
  MODIFY COLUMN `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '关联行程标识，对应 payload.itineraryId',
  MODIFY COLUMN `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `payload` JSON NOT NULL COMMENT '行程邀请完整 JSON，字段结构见对应 Java 领域记录';

ALTER TABLE `travel_comments`
  COMMENT='行程留言',
  MODIFY COLUMN `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '行程留言标识，主键',
  MODIFY COLUMN `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '关联行程标识，对应 payload.itineraryId',
  MODIFY COLUMN `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `payload` JSON NOT NULL COMMENT '行程留言完整 JSON，字段结构见对应 Java 领域记录';

ALTER TABLE `travel_changelog`
  COMMENT='行程修改记录',
  MODIFY COLUMN `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '行程修改记录标识，主键',
  MODIFY COLUMN `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '关联行程标识，对应 payload.itineraryId',
  MODIFY COLUMN `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `payload` JSON NOT NULL COMMENT '行程修改记录完整 JSON，字段结构见对应 Java 领域记录';

ALTER TABLE `travel_candidates`
  COMMENT='决策候选项',
  MODIFY COLUMN `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '决策候选项标识，主键',
  MODIFY COLUMN `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '关联行程标识，对应 payload.itineraryId',
  MODIFY COLUMN `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `payload` JSON NOT NULL COMMENT '决策候选项完整 JSON，字段结构见对应 Java 领域记录';

ALTER TABLE `travel_votes`
  COMMENT='候选投票',
  MODIFY COLUMN `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '候选投票标识，主键',
  MODIFY COLUMN `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '关联行程标识，对应 payload.itineraryId',
  MODIFY COLUMN `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '关联候选标识，对应 payload.candidateId',
  MODIFY COLUMN `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '投票用户名，对应 payload.voter',
  MODIFY COLUMN `payload` JSON NOT NULL COMMENT '候选投票完整 JSON，字段结构见对应 Java 领域记录';

ALTER TABLE `travel_demo_ticket_orders`
  COMMENT='沙箱演示订单',
  MODIFY COLUMN `id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '沙箱演示订单标识，主键',
  MODIFY COLUMN `scope_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `ref_id` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '预留字段，当前业务写入不使用',
  MODIFY COLUMN `actor` VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL COMMENT '订单所属用户名，对应 payload.owner',
  MODIFY COLUMN `payload` JSON NOT NULL COMMENT '沙箱演示订单完整 JSON，字段结构见对应 Java 领域记录';

ALTER TABLE `travel_import_history` COMMENT='JSON 导入完成记录，不是表结构迁移版本',
  MODIFY COLUMN `version` INT NOT NULL COMMENT '一次性 JSON 导入版本；版本 1 表示已成功导入';
