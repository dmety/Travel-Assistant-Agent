package com.travelassistant.server.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;

/** 按实体逐行保存；复杂聚合保留 JSON，标识及关联字段可索引查询。表名只接受固定白名单。 */
final class JdbcRecordTable<T> {
    static final Set<String> TABLES =
            Set.of(
                    "accounts",
                    "itineraries",
                    "invitations",
                    "comments",
                    "changelog",
                    "candidates",
                    "votes",
                    "demo_ticket_orders");
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Class<T> type;
    private final String table;
    private final List<String> columns;

    JdbcRecordTable(JdbcTemplate jdbc, ObjectMapper mapper, Class<T> type, String table) {
        if (!TABLES.contains(table)) {
            throw new IllegalArgumentException("Unknown table");
        }
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.type = type;
        this.table = "travel_" + table;
        this.columns =
                switch (table) {
                    case "invitations", "comments", "changelog", "candidates" ->
                            List.of("itinerary_id");
                    case "votes" -> List.of("itinerary_id", "candidate_id", "voter");
                    case "demo_ticket_orders" -> List.of("owner");
                    default -> List.of();
                };
    }

    List<T> all() {
        return query("1=1");
    }

    // 只读取 JSON 数据并还原为 Java 对象。条件由 Store 提供，参数通过 ? 绑定。
    List<T> query(String predicate, Object... args) {
        return jdbc.query(
                "SELECT payload FROM " + table + " WHERE " + predicate,
                (rs, row) -> decode(rs.getString(1)),
                args);
    }

    // 按主键查询一条记录，查不到时返回空 Optional。
    Optional<T> find(String id) {
        return query("id = ?", id).stream().findFirst();
    }

    // 直接插入新记录，主键或唯一键重复时由数据库报错。
    void insert(String id, String scope, String ref, String actor, T value) {
        write(id, scope, ref, actor, value, false);
    }

    // 保存记录。主键或唯一键冲突时更新已有行的编号、关联字段和 JSON。
    void save(String id, String scope, String ref, String actor, T value) {
        write(id, scope, ref, actor, value, true);
    }

    private void write(String id, String scope, String ref, String actor, T value, boolean upsert) {
        var names = new ArrayList<>(List.of("id", "payload"));
        var values = new ArrayList<Object>();
        values.add(id);
        values.add(encode(value));
        for (String column : columns) {
            names.add(column);
            values.add(
                    switch (column) {
                        case "itinerary_id" -> scope;
                        case "candidate_id" -> ref;
                        case "voter", "owner" -> actor;
                        default -> throw new IllegalStateException("Unknown column");
                    });
        }
        String placeholders = String.join(", ", java.util.Collections.nCopies(names.size(), "?"));
        String sql =
                "INSERT INTO "
                        + table
                        + " ("
                        + String.join(", ", names)
                        + ") VALUES ("
                        + placeholders
                        + ")";
        if (upsert) {
            // 编号已存在时更新数据和关联列；实际值仍由 JDBC 绑定。
            sql +=
                    " ON DUPLICATE KEY UPDATE "
                            + names.stream()
                                    .filter(n -> !n.equals("id"))
                                    .map(n -> n + " = VALUES(" + n + ")")
                                    .collect(java.util.stream.Collectors.joining(", "));
        }
        jdbc.update(sql, values.toArray());
    }

    boolean updateVersioned(String id, long version, T value) {
        return jdbc.update(
                        "UPDATE "
                                + table
                                + " SET payload = ? WHERE id = ? "
                                + "AND CAST(JSON_UNQUOTE(JSON_EXTRACT(payload, '$.version')) AS UNSIGNED) = ?",
                        encode(value),
                        id,
                        version)
                == 1;
    }

    // 按 Store 提供的条件删除，返回受影响的行数。
    int delete(String predicate, Object... args) {
        return jdbc.update("DELETE FROM " + table + " WHERE " + predicate, args);
    }

    private String encode(T value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Cannot serialize " + table);
        }
    }

    private T decode(String value) {
        try {
            return mapper.readerFor(type)
                    .without(
                            com.fasterxml.jackson.databind.DeserializationFeature
                                    .FAIL_ON_UNKNOWN_PROPERTIES)
                    .readValue(value);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Cannot deserialize " + table);
        }
    }
}
