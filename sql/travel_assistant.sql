-- Travel Assistant MySQL 8 初始化。
SET NAMES utf8mb4;
CREATE DATABASE IF NOT EXISTS travel_assistant CHARACTER SET utf8mb4 COLLATE utf8mb4_bin;
USE travel_assistant;

CREATE TABLE IF NOT EXISTS travel_id_sequence (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY COMMENT '业务编号'
) ENGINE=InnoDB COMMENT='业务编号分配';

CREATE TABLE IF NOT EXISTS travel_accounts (
  id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '用户名',
  payload JSON NOT NULL COMMENT '账号数据'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='账号';

CREATE TABLE IF NOT EXISTS travel_itineraries (
  id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '行程编号',
  payload JSON NOT NULL COMMENT '行程数据'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='行程';

CREATE TABLE IF NOT EXISTS travel_invitations (
  id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '行程邀请编号',
  itinerary_id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '行程编号',
  payload JSON NOT NULL COMMENT '行程邀请数据',
  INDEX ix_itinerary (itinerary_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='行程邀请';

CREATE TABLE IF NOT EXISTS travel_comments (
  id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '行程留言编号',
  itinerary_id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '行程编号',
  payload JSON NOT NULL COMMENT '行程留言数据',
  INDEX ix_itinerary (itinerary_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='行程留言';

CREATE TABLE IF NOT EXISTS travel_changelog (
  id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '行程修改记录编号',
  itinerary_id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '行程编号',
  payload JSON NOT NULL COMMENT '行程修改记录数据',
  INDEX ix_itinerary (itinerary_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='行程修改记录';

CREATE TABLE IF NOT EXISTS travel_candidates (
  id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '决策候选项编号',
  itinerary_id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '行程编号',
  payload JSON NOT NULL COMMENT '决策候选项数据',
  INDEX ix_itinerary (itinerary_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='决策候选项';

CREATE TABLE IF NOT EXISTS travel_votes (
  id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '候选投票编号',
  itinerary_id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '行程编号',
  candidate_id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '候选编号',
  voter VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '投票用户',
  payload JSON NOT NULL COMMENT '候选投票数据',
  INDEX ix_itinerary (itinerary_id),
  UNIQUE KEY uq_vote (candidate_id, voter)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='候选投票';

CREATE TABLE IF NOT EXISTS travel_demo_ticket_orders (
  id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '演示订单编号',
  owner VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin COMMENT '订单用户',
  payload JSON NOT NULL COMMENT '演示订单数据',
  INDEX ix_owner (owner)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='演示订单';

-- 导入成功后由程序写入版本 1。
CREATE TABLE IF NOT EXISTS travel_import_history (
  version INT PRIMARY KEY COMMENT '导入版本'
) ENGINE=InnoDB COMMENT='导入记录';
