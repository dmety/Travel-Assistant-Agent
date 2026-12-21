-- MySQL 8。停止服务并备份数据库后执行。DDL 会隐式提交。
-- 将通用关联列换成业务列，保留业务使用的值和 JSON。
SET NAMES utf8mb4;
USE travel_assistant;
DROP PROCEDURE IF EXISTS simplify_travel_columns;
DELIMITER //
CREATE PROCEDURE simplify_travel_columns()
BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema=DATABASE() AND table_name='travel_accounts' AND column_name='scope_id') THEN
    ALTER TABLE travel_invitations ADD COLUMN itinerary_id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '行程编号' AFTER id;
    ALTER TABLE travel_comments ADD COLUMN itinerary_id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '行程编号' AFTER id;
    ALTER TABLE travel_changelog ADD COLUMN itinerary_id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '行程编号' AFTER id;
    ALTER TABLE travel_candidates ADD COLUMN itinerary_id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '行程编号' AFTER id;
    ALTER TABLE travel_votes ADD COLUMN itinerary_id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '行程编号' AFTER id;
    ALTER TABLE travel_votes
      ADD COLUMN candidate_id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '候选编号' AFTER itinerary_id,
      ADD COLUMN voter VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '投票用户' AFTER candidate_id;
    ALTER TABLE travel_demo_ticket_orders ADD COLUMN owner VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '订单用户' AFTER id;
    UPDATE travel_invitations SET itinerary_id=scope_id;
    UPDATE travel_comments SET itinerary_id=scope_id;
    UPDATE travel_changelog SET itinerary_id=scope_id;
    UPDATE travel_candidates SET itinerary_id=scope_id;
    UPDATE travel_votes SET itinerary_id=scope_id, candidate_id=ref_id, voter=actor;
    UPDATE travel_demo_ticket_orders SET owner=actor;
    ALTER TABLE travel_accounts
      DROP INDEX ix_scope, DROP INDEX ix_actor, DROP COLUMN scope_id, DROP COLUMN ref_id, DROP COLUMN actor;
    ALTER TABLE travel_itineraries
      DROP INDEX ix_scope, DROP INDEX ix_actor, DROP COLUMN scope_id, DROP COLUMN ref_id, DROP COLUMN actor;
    ALTER TABLE travel_invitations
      DROP INDEX ix_scope, DROP INDEX ix_actor, DROP COLUMN scope_id, DROP COLUMN ref_id, DROP COLUMN actor,
      ADD INDEX ix_itinerary (itinerary_id);
    ALTER TABLE travel_comments
      DROP INDEX ix_scope, DROP INDEX ix_actor, DROP COLUMN scope_id, DROP COLUMN ref_id, DROP COLUMN actor,
      ADD INDEX ix_itinerary (itinerary_id);
    ALTER TABLE travel_changelog
      DROP INDEX ix_scope, DROP INDEX ix_actor, DROP COLUMN scope_id, DROP COLUMN ref_id, DROP COLUMN actor,
      ADD INDEX ix_itinerary (itinerary_id);
    ALTER TABLE travel_candidates
      DROP INDEX ix_scope, DROP INDEX ix_actor, DROP COLUMN scope_id, DROP COLUMN ref_id, DROP COLUMN actor,
      ADD INDEX ix_itinerary (itinerary_id);
    ALTER TABLE travel_votes
      DROP INDEX ix_scope, DROP INDEX ix_actor, DROP INDEX uq_vote, DROP COLUMN scope_id, DROP COLUMN ref_id, DROP COLUMN actor,
      ADD INDEX ix_itinerary (itinerary_id), ADD UNIQUE KEY uq_vote (candidate_id, voter);
    ALTER TABLE travel_demo_ticket_orders
      DROP INDEX ix_scope, DROP INDEX ix_actor, DROP COLUMN scope_id, DROP COLUMN ref_id, DROP COLUMN actor, ADD INDEX ix_owner (owner);
  END IF;
END//
DELIMITER ;
CALL simplify_travel_columns();
DROP PROCEDURE simplify_travel_columns;
