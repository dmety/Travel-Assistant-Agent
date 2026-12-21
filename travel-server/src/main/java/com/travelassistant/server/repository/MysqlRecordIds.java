package com.travelassistant.server.repository;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "travel.persistence", havingValue = "mysql")
public class MysqlRecordIds implements RecordIds {
    private final JdbcTemplate jdbc;

    public MysqlRecordIds(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        // 自增表负责分配业务编号。
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS travel_id_sequence "
                        + "(id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY) ENGINE=InnoDB COMMENT='业务编号分配'");
        // 兼容已有数字编号，避免与历史业务记录冲突。
        Long max =
                jdbc.queryForObject(
                        """
        SELECT COALESCE(MAX(CAST(id AS UNSIGNED)), 0) FROM (
          SELECT id FROM travel_itineraries UNION ALL SELECT id FROM travel_invitations
          UNION ALL SELECT id FROM travel_comments UNION ALL SELECT id FROM travel_changelog
          UNION ALL SELECT id FROM travel_candidates UNION ALL SELECT id FROM travel_votes
          UNION ALL SELECT id FROM travel_demo_ticket_orders
        ) existing_ids WHERE id REGEXP '^[1-9][0-9]{0,17}$'
        """,
                        Long.class);
        if (max != null && max > 0) {
            jdbc.update("INSERT IGNORE INTO travel_id_sequence (id) VALUES (?)", max);
        }
    }

    @Override
    public String next() {
        // 插入空行获取自增编号，再以字符串形式交给业务层。
        var keys = new GeneratedKeyHolder();
        jdbc.update(
                connection ->
                        connection.prepareStatement(
                                "INSERT INTO travel_id_sequence () VALUES ()", new String[] {"id"}),
                keys);
        Number id = keys.getKey();
        if (id == null) {
            throw new IllegalStateException("未取得业务编号");
        }
        return id.toString();
    }
}
