package com.travelassistant.server.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.travelassistant.server.domain.collaboration.ChangeEntry;
import com.travelassistant.server.domain.collaboration.Comment;
import com.travelassistant.server.domain.decision.Candidate;
import com.travelassistant.server.domain.decision.Vote;
import com.travelassistant.server.domain.invitation.Invitation;
import com.travelassistant.server.domain.itinerary.Itinerary;
import com.travelassistant.server.domain.ticket.DemoTicketOrder;
import com.zaxxer.hikari.HikariDataSource;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** MySQL 模式不加载业务 JSON、不建立进程内业务副本。保留现有服务接口，仍按单实例部署。 */
@Configuration(proxyBeanMethods = false)
@org.springframework.boot.context.properties.EnableConfigurationProperties
@ConditionalOnProperty(name = "travel.persistence", havingValue = "mysql")
public class MysqlPersistenceConfiguration {
    @Bean(destroyMethod = "close")
    @org.springframework.boot.context.properties.ConfigurationProperties("spring.datasource.hikari")
    HikariDataSource mysqlDataSource(
            @Value("${spring.datasource.url}") String url,
            @Value("${spring.datasource.username}") String username,
            @Value("${spring.datasource.password}") String password) {
        HikariDataSource ds = new HikariDataSource();
        ds.setJdbcUrl(url);
        ds.setUsername(username);
        ds.setPassword(password);
        return ds;
    }

    @Bean
    JdbcTemplate mysqlJdbc(
            HikariDataSource ds,
            ObjectMapper mapper,
            @Value("${travel.data-directory}") String directory,
            @Value("${travel.mysql.import-json:false}") boolean importJson) {
        JdbcTemplate jdbc = new JdbcTemplate(ds);
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS travel_wishes ("
                        + "id BIGINT AUTO_INCREMENT PRIMARY KEY, owner VARCHAR(191) NOT NULL, "
                        + "city VARCHAR(100) NOT NULL, name VARCHAR(255) NOT NULL, tag VARCHAR(120), "
                        + "description TEXT, image VARCHAR(512), UNIQUE KEY uq_wish(owner,city,name)"
                        + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin");
        // 启动时创建缺失的业务表。IF NOT EXISTS 不会修改已有表结构。
        for (String table : JdbcRecordTable.TABLES) {
            String title =
                    switch (table) {
                        case "accounts" -> "账号";
                        case "itineraries" -> "行程聚合";
                        case "invitations" -> "行程邀请";
                        case "comments" -> "行程留言";
                        case "changelog" -> "行程修改记录";
                        case "candidates" -> "决策候选项";
                        case "votes" -> "候选投票";
                        case "demo_ticket_orders" -> "沙箱演示订单";
                        default -> throw new IllegalArgumentException("Unknown table");
                    };
            String relations =
                    switch (table) {
                        case "invitations", "comments", "changelog", "candidates" ->
                                "itinerary_id VARCHAR(191) COLLATE utf8mb4_bin COMMENT '行程编号', INDEX ix_itinerary (itinerary_id), ";
                        case "votes" ->
                                "itinerary_id VARCHAR(191) COLLATE utf8mb4_bin COMMENT '行程编号', "
                                        + "candidate_id VARCHAR(191) COLLATE utf8mb4_bin COMMENT '候选编号', "
                                        + "voter VARCHAR(191) COLLATE utf8mb4_bin COMMENT '投票用户', "
                                        + "INDEX ix_itinerary (itinerary_id), UNIQUE KEY uq_vote (candidate_id, voter), ";
                        case "demo_ticket_orders" ->
                                "owner VARCHAR(191) COLLATE utf8mb4_bin COMMENT '订单用户', INDEX ix_owner (owner), ";
                        default -> "";
                    };
            // 关联列用于按行程、候选或用户查询；投票表额外限制同一人对同一候选的重复投票。
            jdbc.execute(
                    "CREATE TABLE IF NOT EXISTS travel_"
                            + table
                            + " ("
                            + "id VARCHAR(191) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin PRIMARY KEY COMMENT '"
                            + (table.equals("accounts") ? "账号用户名，区分大小写，主键" : title + "标识，主键")
                            + "', "
                            + relations
                            + "payload JSON NOT NULL COMMENT '"
                            + title
                            + "数据'"
                            + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='"
                            + title
                            + "'");
        }
        // 导入成功后才写版本标记，避免启动时重复导入。
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS travel_import_history (version INT PRIMARY KEY COMMENT '一次性 JSON 导入版本；版本 1 表示已成功导入') ENGINE=InnoDB COMMENT='JSON 导入完成记录，不是表结构迁移版本'");
        if (importJson) {
            importJson(
                    jdbc,
                    mapper,
                    directory,
                    new TransactionTemplate(new DataSourceTransactionManager(ds)));
        }
        jdbc.execute(
                "CREATE TABLE IF NOT EXISTS travel_itinerary_access (username VARCHAR(191) COLLATE utf8mb4_bin NOT NULL, "
                        + "itinerary_id VARCHAR(191) COLLATE utf8mb4_bin NOT NULL, PRIMARY KEY(username,itinerary_id), "
                        + "INDEX ix_itinerary(itinerary_id)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='行程可见用户索引'");
        jdbc.update(
                "INSERT IGNORE INTO travel_itinerary_access(username,itinerary_id) "
                        + "SELECT JSON_UNQUOTE(JSON_EXTRACT(payload,'$.owner')), id FROM travel_itineraries "
                        + "WHERE JSON_EXTRACT(payload,'$.owner') IS NOT NULL");
        jdbc.update(
                "INSERT IGNORE INTO travel_itinerary_access(username,itinerary_id) "
                        + "SELECT m.username, t.id FROM travel_itineraries t JOIN JSON_TABLE(t.payload, '$.members[*]' "
                        + "COLUMNS(username VARCHAR(191) PATH '$.username')) m WHERE m.username IS NOT NULL");
        return jdbc;
    }

    /** 显式一次性导入；目标必须为空，所有业务表与完成标记在同一事务提交。 */
    void importJson(
            JdbcTemplate jdbc, ObjectMapper mapper, String directory, TransactionTemplate tx) {
        tx.executeWithoutResult(
                status -> {
                    // 已完成过导入就跳过；目标业务表有数据时拒绝覆盖。查询数据
                    if (!jdbc.queryForList(
                                    "SELECT version FROM travel_import_history WHERE version = 1")
                            .isEmpty()) {
                        return;
                    }
                    for (String table : JdbcRecordTable.TABLES) {
                        if (jdbc.queryForObject("SELECT COUNT(*) FROM travel_" + table, Long.class)
                                != 0) {
                            throw new IllegalStateException(
                                    "JSON import requires empty business tables; existing data was not changed");
                        }
                    }
                    if (JdbcRecordTable.TABLES.stream()
                            .noneMatch(
                                    table ->
                                            java.nio.file.Files.isRegularFile(
                                                    java.nio.file.Path.of(
                                                            directory, table + ".json")))) {
                        throw new IllegalStateException(
                                "No business JSON files found; check TRAVEL_DATA_DIR");
                    }
                    for (String table : JdbcRecordTable.TABLES) {
                        java.nio.file.Path file = java.nio.file.Path.of(directory, table + ".json");
                        if (!java.nio.file.Files.exists(file)) {
                            continue;
                        }
                        try {
                            var data = mapper.readTree(file.toFile());
                            if (!data.isArray()) {
                                throw new IllegalStateException("Expected JSON array: " + table);
                            }
                            var rows =
                                    new JdbcRecordTable<>(
                                            jdbc,
                                            mapper,
                                            com.fasterxml.jackson.databind.JsonNode.class,
                                            table);
                            for (var item : data) {
                                String id =
                                        item.path(table.equals("accounts") ? "username" : "id")
                                                .asText();
                                if (id.isBlank()) {
                                    throw new IllegalStateException(
                                            "Missing record identifier: " + table);
                                }
                                rows.insert(
                                        id,
                                        text(item, "itineraryId"),
                                        text(item, "candidateId"),
                                        text(item, table.equals("votes") ? "voter" : "owner"),
                                        item);
                            }
                        } catch (java.io.IOException e) {
                            // 不把源文件内容（可能包含账号和行程）带入异常日志。
                            throw new IllegalStateException("Cannot read JSON import: " + table);
                        }
                    }
                    // 全部记录导入成功后，在同一事务中写入完成标记。
                    jdbc.update("INSERT INTO travel_import_history (version) VALUES (1)");
                });
    }

    private static String text(com.fasterxml.jackson.databind.JsonNode node, String name) {
        return node.hasNonNull(name) ? node.get(name).asText() : null;
    }

    @Bean
    TransactionTemplate mysqlTransactions(HikariDataSource ds) {
        return new TransactionTemplate(new DataSourceTransactionManager(ds));
    }

    @Bean
    AccountStore mysqlAccounts(JdbcTemplate jdbc, ObjectMapper mapper) {
        var rows = new JdbcRecordTable<>(jdbc, mapper, Account.class, "accounts");
        return new AccountStore(mapper, ".") {
            @Override
            public void init() {}

            @Override
            public Optional<Account> findByUsername(String name) {
                return rows.find(name);
            }

            @Override
            public boolean exists(String name) {
                return rows.find(name).isPresent();
            }

            @Override
            public boolean createIfAbsent(Account a) {
                try {
                    rows.insert(a.username(), null, null, null, a);
                    return true;
                } catch (DuplicateKeyException e) {
                    return false;
                }
            }
        };
    }

    @Bean
    ItineraryStore mysqlItineraries(
            JdbcTemplate jdbc, ObjectMapper mapper, TransactionTemplate tx) {
        // 行程按主键读写，归属和方案保存在 payload 中。
        var rows = new JdbcRecordTable<>(jdbc, mapper, Itinerary.class, "itineraries");
        return new ItineraryStore(mapper, ".") {
            @Override
            public void init() {}

            // JDBC 按 id 读取 payload 并还原为 Itinerary。
            @Override
            public Optional<Itinerary> findById(String id) {
                return rows.find(id);
            }

            @Override
            public List<Itinerary> findAll() {
                return rows.all();
            }

            @Override
            public List<Itinerary> findForUser(String user) {
                return rows.query(
                        "id IN (SELECT itinerary_id FROM travel_itinerary_access WHERE username = ?)",
                        user);
            }

            private void access(Itinerary value) {
                jdbc.update(
                        "DELETE FROM travel_itinerary_access WHERE itinerary_id = ?", value.id());
                var users = new java.util.HashSet<String>();
                users.add(value.owner());
                value.members().forEach(m -> users.add(m.username()));
                users.forEach(
                        u ->
                                jdbc.update(
                                        "INSERT INTO travel_itinerary_access(username,itinerary_id) VALUES (?,?)",
                                        u,
                                        value.id()));
            }

            // 保存完整行程 JSON，底层通过主键冲突更新已有记录。
            @Override
            public void save(Itinerary value) {
                tx.executeWithoutResult(
                        s -> {
                            rows.save(value.id(), null, null, null, value);
                            access(value);
                        });
            }

            @Override
            public void saveVersioned(Itinerary value, long expectedVersion) {
                tx.executeWithoutResult(
                        s -> {
                            if (!rows.updateVersioned(value.id(), expectedVersion, value)) {
                                throw new com.travelassistant.server.service.itinerary
                                        .VersionConflictException(
                                        rows.find(value.id()).map(Itinerary::version).orElse(-1L));
                            }
                            access(value);
                        });
            }

            @Override
            public void delete(String id) {
                tx.executeWithoutResult(
                        s -> {
                            rows.delete("id = ?", id);
                            jdbc.update(
                                    "DELETE FROM travel_itinerary_access WHERE itinerary_id = ?",
                                    id);
                        });
            }
        };
    }

    @Bean
    InvitationStore mysqlInvitations(
            JdbcTemplate jdbc, ObjectMapper mapper, TransactionTemplate tx) {
        // itinerary_id 保存行程编号，用于查询某个行程的邀请。
        var rows = new JdbcRecordTable<>(jdbc, mapper, Invitation.class, "invitations");
        return new InvitationStore(mapper, ".") {
            @Override
            public void init() {}

            @Override
            public List<Invitation> findAll() {
                return rows.all();
            }

            @Override
            public Optional<Invitation> findById(String id) {
                return rows.find(id);
            }

            @Override
            public List<Invitation> findByItinerary(String id) {
                return rows.query("itinerary_id = ?", id);
            }

            @Override
            public Invitation save(Invitation v) {
                rows.save(v.id(), v.itineraryId(), null, null, v);
                return v;
            }

            @Override
            public void saveAll(List<Invitation> changed) {
                if (changed != null) {
                    tx.executeWithoutResult(status -> changed.forEach(this::save));
                }
            }
        };
    }

    @Bean
    DemoTicketOrderStore mysqlOrders(JdbcTemplate jdbc, ObjectMapper mapper) {
        // owner 保存订单所属用户名，用于查询个人订单。
        var rows = new JdbcRecordTable<>(jdbc, mapper, DemoTicketOrder.class, "demo_ticket_orders");
        return new DemoTicketOrderStore(mapper, ".") {
            @Override
            public void init() {}

            @Override
            public Optional<DemoTicketOrder> find(String id) {
                return rows.find(id);
            }

            @Override
            public List<DemoTicketOrder> findByOwner(String owner) {
                return rows.query("owner = ?", owner);
            }

            @Override
            public void save(DemoTicketOrder v) {
                rows.save(v.id(), null, null, v.owner(), v);
            }
        };
    }

    @Bean
    CollaborationStore mysqlCollaboration(
            JdbcTemplate jdbc, ObjectMapper mapper, TransactionTemplate tx) {
        // 修改记录允许失败。使用保存点使插入和裁剪同时回滚，避免把外层行程事务标成仅可回滚。
        var changeWrites =
                new TransactionTemplate(
                        java.util.Objects.requireNonNull(tx.getTransactionManager()));
        changeWrites.setPropagationBehavior(
                org.springframework.transaction.TransactionDefinition.PROPAGATION_NESTED);
        // 留言和修改记录按 itinerary_id 查询或清理。

        var comments = new JdbcRecordTable<>(jdbc, mapper, Comment.class, "comments");
        var changes = new JdbcRecordTable<>(jdbc, mapper, ChangeEntry.class, "changelog");
        Comparator<ChangeEntry> order =
                Comparator.comparing(ChangeEntry::at).thenComparingLong(ChangeEntry::version);
        return new CollaborationStore(mapper, ".") {
            @Override
            public void init() {}

            @Override
            public List<Comment> findComments(String id) {
                return comments.query("itinerary_id = ?", id).stream()
                        .sorted(Comparator.comparing(Comment::createdAt))
                        .toList();
            }

            @Override
            public Comment addComment(Comment v) {
                comments.insert(v.id(), v.itineraryId(), null, null, v);
                return v;
            }

            @Override
            public List<ChangeEntry> findChanges(String id, int limit) {
                return changes.query("itinerary_id = ?", id).stream()
                        .sorted(order.reversed())
                        .limit(limit <= 0 ? 50 : limit)
                        .toList();
            }

            @Override
            public synchronized void addChange(ChangeEntry v) {
                changeWrites.executeWithoutResult(
                        status -> {
                            changes.insert(v.id(), v.itineraryId(), null, null, v);
                            var all =
                                    changes.query("itinerary_id = ?", v.itineraryId()).stream()
                                            .sorted(order)
                                            .toList();
                            all.stream()
                                    .limit(Math.max(0, all.size() - MAX_CHANGES_PER_ITINERARY))
                                    .forEach(c -> changes.delete("id = ?", c.id()));
                        });
            }

            @Override
            public void purge(String id) {
                tx.executeWithoutResult(
                        status -> {
                            comments.delete("itinerary_id = ?", id);
                            changes.delete("itinerary_id = ?", id);
                        });
            }
        };
    }

    @Bean
    DecisionStore mysqlDecisions(JdbcTemplate jdbc, ObjectMapper mapper, TransactionTemplate tx) {
        // 候选和选票通过 itinerary_id 关联行程，选票的 candidate_id 指向候选。
        var candidates = new JdbcRecordTable<>(jdbc, mapper, Candidate.class, "candidates");
        var votes = new JdbcRecordTable<>(jdbc, mapper, Vote.class, "votes");
        return new DecisionStore(mapper, ".") {
            @Override
            public void init() {}

            @Override
            public List<Candidate> findCandidates(String id) {
                return candidates.query("itinerary_id = ?", id).stream()
                        .sorted(Comparator.comparing(Candidate::createdAt))
                        .toList();
            }

            @Override
            public Optional<Candidate> findCandidate(String id, String candidate) {
                return candidates.query("itinerary_id = ? AND id = ?", id, candidate).stream()
                        .findFirst();
            }

            @Override
            public void updateCandidate(Candidate v) {
                candidates.save(v.id(), v.itineraryId(), null, null, v);
            }

            @Override
            public Candidate addCandidate(Candidate v) {
                candidates.insert(v.id(), v.itineraryId(), null, null, v);
                return v;
            }

            @Override
            public void deleteCandidate(String id, String candidate) {
                tx.executeWithoutResult(
                        status -> {
                            candidates.delete("itinerary_id = ? AND id = ?", id, candidate);
                            votes.delete("itinerary_id = ? AND candidate_id = ?", id, candidate);
                        });
            }

            @Override
            public List<Vote> findVotes(String id) {
                return votes.query("itinerary_id = ?", id).stream()
                        .sorted(Comparator.comparing(Vote::votedAt))
                        .toList();
            }

            @Override
            public List<Vote> findVotes(String id, String candidate) {
                return votes.query("itinerary_id = ? AND candidate_id = ?", id, candidate).stream()
                        .sorted(Comparator.comparing(Vote::votedAt))
                        .toList();
            }

            @Override
            public Optional<Vote> findVote(String candidate, String voter) {
                return votes.query("candidate_id = ? AND voter = ?", candidate, voter).stream()
                        .findFirst();
            }

            @Override
            public Vote saveVote(Vote v) {
                votes.save(v.id(), v.itineraryId(), v.candidateId(), v.voter(), v);
                return v;
            }

            @Override
            public boolean removeVote(String candidate, String voter) {
                return votes.delete("candidate_id = ? AND voter = ?", candidate, voter) > 0;
            }

            @Override
            public void purge(String id) {
                tx.executeWithoutResult(
                        status -> {
                            candidates.delete("itinerary_id = ?", id);
                            votes.delete("itinerary_id = ?", id);
                        });
            }
        };
    }
}
