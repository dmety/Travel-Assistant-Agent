-- MySQL 8。执行前停止旅行助手服务和所有写入方，完成后再启动。
-- 保留映射表用于追查旧编号。旧链接需要换成新编号。
SET NAMES utf8mb4;
USE travel_assistant;
CREATE TABLE IF NOT EXISTS travel_id_sequence (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY
) ENGINE=InnoDB COMMENT='业务编号分配';
CREATE TABLE IF NOT EXISTS travel_id_migration_map (
  entity VARCHAR(40) NOT NULL,
  old_id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  new_id BIGINT NOT NULL,
  PRIMARY KEY (entity, old_id),
  UNIQUE KEY uq_new_id (new_id)
) ENGINE=InnoDB COMMENT='旧编号映射';

DROP PROCEDURE IF EXISTS migrate_travel_record_ids;
DELIMITER //
CREATE PROCEDURE migrate_travel_record_ids()
BEGIN
  DECLARE finished INT DEFAULT 0;
  DECLARE v_entity VARCHAR(40);
  DECLARE v_old VARCHAR(191);
  DECLARE v_new BIGINT;
  DECLARE v_max BIGINT;
  DECLARE ids CURSOR FOR
    SELECT entity, old_id FROM (
          SELECT 'itineraries' AS entity, id AS old_id FROM travel_itineraries
          UNION ALL SELECT 'invitations' AS entity, id AS old_id FROM travel_invitations
          UNION ALL SELECT 'comments' AS entity, id AS old_id FROM travel_comments
          UNION ALL SELECT 'changelog' AS entity, id AS old_id FROM travel_changelog
          UNION ALL SELECT 'candidates' AS entity, id AS old_id FROM travel_candidates
          UNION ALL SELECT 'votes' AS entity, id AS old_id FROM travel_votes
          UNION ALL SELECT 'demo_ticket_orders' AS entity, id AS old_id FROM travel_demo_ticket_orders
    ) all_ids
    WHERE old_id REGEXP '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'
    ORDER BY entity, old_id;
  DECLARE CONTINUE HANDLER FOR NOT FOUND SET finished=1;
  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    ROLLBACK;
    RESIGNAL;
  END;

  START TRANSACTION;
  SELECT COALESCE(MAX(CAST(old_id AS UNSIGNED)),0) INTO v_max FROM (
          SELECT 'itineraries' AS entity, id AS old_id FROM travel_itineraries
          UNION ALL SELECT 'invitations' AS entity, id AS old_id FROM travel_invitations
          UNION ALL SELECT 'comments' AS entity, id AS old_id FROM travel_comments
          UNION ALL SELECT 'changelog' AS entity, id AS old_id FROM travel_changelog
          UNION ALL SELECT 'candidates' AS entity, id AS old_id FROM travel_candidates
          UNION ALL SELECT 'votes' AS entity, id AS old_id FROM travel_votes
          UNION ALL SELECT 'demo_ticket_orders' AS entity, id AS old_id FROM travel_demo_ticket_orders
  ) all_ids WHERE old_id REGEXP '^[1-9][0-9]{0,17}$';
  IF v_max > 0 THEN
    INSERT IGNORE INTO travel_id_sequence (id) VALUES (v_max);
  END IF;
  OPEN ids;
  read_loop: LOOP
    FETCH ids INTO v_entity, v_old;
    IF finished=1 THEN LEAVE read_loop; END IF;
    IF NOT EXISTS (SELECT 1 FROM travel_id_migration_map WHERE entity=v_entity AND old_id=v_old) THEN
      INSERT INTO travel_id_sequence () VALUES ();
      SET v_new=LAST_INSERT_ID();
      INSERT INTO travel_id_migration_map (entity,old_id,new_id) VALUES (v_entity,v_old,v_new);
    END IF;
  END LOOP;
  CLOSE ids;

  UPDATE travel_invitations t JOIN travel_id_migration_map m
    ON m.entity='itineraries' AND t.itinerary_id=m.old_id
    SET t.itinerary_id=CAST(m.new_id AS CHAR),
        t.payload=JSON_SET(t.payload, '$.itineraryId', CAST(m.new_id AS CHAR));
  UPDATE travel_comments t JOIN travel_id_migration_map m
    ON m.entity='itineraries' AND t.itinerary_id=m.old_id
    SET t.itinerary_id=CAST(m.new_id AS CHAR),
        t.payload=JSON_SET(t.payload, '$.itineraryId', CAST(m.new_id AS CHAR));
  UPDATE travel_changelog t JOIN travel_id_migration_map m
    ON m.entity='itineraries' AND t.itinerary_id=m.old_id
    SET t.itinerary_id=CAST(m.new_id AS CHAR),
        t.payload=JSON_SET(t.payload, '$.itineraryId', CAST(m.new_id AS CHAR));
  UPDATE travel_candidates t JOIN travel_id_migration_map m
    ON m.entity='itineraries' AND t.itinerary_id=m.old_id
    SET t.itinerary_id=CAST(m.new_id AS CHAR),
        t.payload=JSON_SET(t.payload, '$.itineraryId', CAST(m.new_id AS CHAR));
  UPDATE travel_votes t JOIN travel_id_migration_map m
    ON m.entity='itineraries' AND t.itinerary_id=m.old_id
    SET t.itinerary_id=CAST(m.new_id AS CHAR),
        t.payload=JSON_SET(t.payload, '$.itineraryId', CAST(m.new_id AS CHAR));
  UPDATE travel_votes t JOIN travel_id_migration_map m
    ON m.entity='candidates' AND t.candidate_id=m.old_id
    SET t.candidate_id=CAST(m.new_id AS CHAR),
        t.payload=JSON_SET(t.payload, '$.candidateId', CAST(m.new_id AS CHAR));

  UPDATE travel_demo_ticket_orders t JOIN travel_id_migration_map m
    ON m.entity='demo_ticket_orders' AND t.id=m.old_id
    SET t.payload=JSON_SET(t.payload, '$.paymentUri',
      REPLACE(JSON_UNQUOTE(JSON_EXTRACT(t.payload,'$.paymentUri')),
        CONCAT('travel-demo://sandbox/pay/',m.old_id),
        CONCAT('travel-demo://sandbox/pay/',CAST(m.new_id AS CHAR))))
    WHERE JSON_TYPE(JSON_EXTRACT(t.payload,'$.paymentUri'))='STRING'
      AND JSON_UNQUOTE(JSON_EXTRACT(t.payload,'$.paymentUri')) LIKE CONCAT('travel-demo://sandbox/pay/',m.old_id,'?%');

  UPDATE travel_itineraries t JOIN travel_id_migration_map m
    ON m.entity='itineraries' AND t.id=m.old_id
    SET t.id=CAST(m.new_id AS CHAR), t.payload=JSON_SET(t.payload, '$.id', CAST(m.new_id AS CHAR));
  UPDATE travel_invitations t JOIN travel_id_migration_map m
    ON m.entity='invitations' AND t.id=m.old_id
    SET t.id=CAST(m.new_id AS CHAR), t.payload=JSON_SET(t.payload, '$.id', CAST(m.new_id AS CHAR));
  UPDATE travel_comments t JOIN travel_id_migration_map m
    ON m.entity='comments' AND t.id=m.old_id
    SET t.id=CAST(m.new_id AS CHAR), t.payload=JSON_SET(t.payload, '$.id', CAST(m.new_id AS CHAR));
  UPDATE travel_changelog t JOIN travel_id_migration_map m
    ON m.entity='changelog' AND t.id=m.old_id
    SET t.id=CAST(m.new_id AS CHAR), t.payload=JSON_SET(t.payload, '$.id', CAST(m.new_id AS CHAR));
  UPDATE travel_candidates t JOIN travel_id_migration_map m
    ON m.entity='candidates' AND t.id=m.old_id
    SET t.id=CAST(m.new_id AS CHAR), t.payload=JSON_SET(t.payload, '$.id', CAST(m.new_id AS CHAR));
  UPDATE travel_votes t JOIN travel_id_migration_map m
    ON m.entity='votes' AND t.id=m.old_id
    SET t.id=CAST(m.new_id AS CHAR), t.payload=JSON_SET(t.payload, '$.id', CAST(m.new_id AS CHAR));
  UPDATE travel_demo_ticket_orders t JOIN travel_id_migration_map m
    ON m.entity='demo_ticket_orders' AND t.id=m.old_id
    SET t.id=CAST(m.new_id AS CHAR), t.payload=JSON_SET(t.payload, '$.id', CAST(m.new_id AS CHAR));
  COMMIT;
END//
DELIMITER ;
CALL migrate_travel_record_ids();
DROP PROCEDURE migrate_travel_record_ids;
