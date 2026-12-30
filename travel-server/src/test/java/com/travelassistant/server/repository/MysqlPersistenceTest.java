package com.travelassistant.server.repository;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.travelassistant.server.controller.WishController;
import com.travelassistant.server.domain.collaboration.ChangeEntry;
import com.travelassistant.server.domain.decision.Vote;
import com.travelassistant.server.domain.decision.VoteChoice;
import com.travelassistant.server.domain.invitation.Invitation;
import com.travelassistant.server.domain.itinerary.Itinerary;
import com.travelassistant.server.domain.itinerary.Section;
import com.travelassistant.server.service.collaboration.PersistenceChangeLogRecorder;
import com.travelassistant.server.service.invitation.InvitationService;
import com.travelassistant.server.service.itinerary.ItineraryService;
import com.travelassistant.server.service.itinerary.ItineraryWrites;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** H2 只验证适配器行为，真实 MySQL 验证须显式提供专用空测试库。 */
class MysqlPersistenceTest {
    HikariDataSource ds;
    JdbcTemplate jdbc;
    TransactionTemplate tx;
    ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    MysqlPersistenceConfiguration config = new MysqlPersistenceConfiguration();
    @TempDir Path directory;

    @Test
    void jsonStoreRejectsStaleVersion() throws Exception {
        ItineraryStore store = new ItineraryStore(mapper, directory.toString());
        store.init();
        Itinerary it = Itinerary.create("alice", "旅行", null);
        store.save(it);
        store.saveVersioned(it.withArchived(true), it.version());
        assertThatThrownBy(() -> store.saveVersioned(it, it.version()))
                .isInstanceOf(
                        com.travelassistant.server.service.itinerary.VersionConflictException
                                .class);
        store.delete(it.id());
        assertThat(store.findById(it.id())).isEmpty();
    }

    @Test
    void malformedPayloadIsReported() {
        jdbc.update("INSERT INTO travel_itineraries (id, payload) VALUES (?, ?)", "bad", "{");
        assertThatThrownBy(() -> config.mysqlItineraries(jdbc, mapper, tx).findById("bad"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Cannot deserialize");
    }

    @Test
    void serializationFailureIsReported() throws Exception {
        ObjectMapper broken = org.mockito.Mockito.mock(ObjectMapper.class);
        org.mockito.Mockito.when(broken.writeValueAsString(org.mockito.ArgumentMatchers.any()))
                .thenThrow(new com.fasterxml.jackson.core.JsonProcessingException("broken") {});
        assertThatThrownBy(
                        () ->
                                config.mysqlItineraries(jdbc, broken, tx)
                                        .save(Itinerary.create("a", "t", null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Cannot serialize");
    }

    @Test
    void versionedUpdateUsesConditionalSql() {
        JdbcTemplate sql = org.mockito.Mockito.mock(JdbcTemplate.class);
        Itinerary it = Itinerary.create("alice", "旅行", null);
        org.mockito.Mockito.when(
                        sql.update(
                                org.mockito.ArgumentMatchers.anyString(),
                                org.mockito.ArgumentMatchers.any(),
                                org.mockito.ArgumentMatchers.any(),
                                org.mockito.ArgumentMatchers.any()))
                .thenReturn(1);
        ItineraryStore store = config.mysqlItineraries(sql, mapper, tx);
        store.saveVersioned(it, 1);
        org.mockito.Mockito.verify(sql)
                .update(
                        org.mockito.ArgumentMatchers.contains("JSON_EXTRACT"),
                                org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.eq(it.id()),
                                org.mockito.ArgumentMatchers.eq(1L));
        org.mockito.Mockito.reset(sql);
        assertThatThrownBy(() -> store.saveVersioned(it, 1))
                .isInstanceOf(
                        com.travelassistant.server.service.itinerary.VersionConflictException
                                .class);
    }

    @BeforeEach
    void setup() {
        ds = new HikariDataSource();
        ds.setJdbcUrl("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        for (String table : JdbcRecordTable.TABLES) {
            String columns =
                    switch (table) {
                        case "accounts", "itineraries" -> "";
                        case "demo_ticket_orders" -> ", owner VARCHAR(191)";
                        case "votes" ->
                                ", itinerary_id VARCHAR(191), candidate_id VARCHAR(191), voter VARCHAR(191), UNIQUE(candidate_id, voter)";
                        default -> ", itinerary_id VARCHAR(191)";
                    };
            jdbc.execute(
                    "CREATE TABLE travel_"
                            + table
                            + " (id VARCHAR(191) PRIMARY KEY, payload LONGTEXT NOT NULL"
                            + columns
                            + ")");
        }
        jdbc.execute("CREATE TABLE travel_import_history (version INT PRIMARY KEY)");
        jdbc.execute(
                "CREATE TABLE travel_itinerary_access (username VARCHAR(191), itinerary_id VARCHAR(191), PRIMARY KEY(username,itinerary_id))");
    }

    @AfterEach
    void close() {
        ds.close();
    }

    @Test
    void accountsAreUniqueAndReadableByNewAdapter() throws Exception {
        var accounts = config.mysqlAccounts(jdbc, mapper);
        accounts.init();
        assertThat(accounts.createIfAbsent(new Account("Alice", "test-only", List.of()))).isTrue();
        assertThat(accounts.createIfAbsent(new Account("Alice", "replacement", List.of())))
                .isFalse();
        assertThat(
                        config.mysqlAccounts(jdbc, mapper)
                                .findByUsername("Alice")
                                .orElseThrow()
                                .passwordHash())
                .isEqualTo("test-only");
        assertThat(accounts.findByUsername("alice")).isEmpty();
    }

    @Test
    void itineraryUpsertAndDelete() {
        var store = config.mysqlItineraries(jdbc, mapper, tx);
        var value = Itinerary.create("alice", "北京旅行", null);
        store.save(value);
        store.save(value);
        assertThat(store.findForUser("alice")).containsExactly(value);
        assertThat(store.findForUser("bob")).isEmpty();
        var shared =
                value.withMembers(
                        List.of(
                                new com.travelassistant.server.domain.itinerary.Member(
                                        "bob",
                                        java.util.Set.of(
                                                com.travelassistant.server.domain.itinerary.Section
                                                        .DAILY))));
        store.save(shared);
        assertThat(store.findForUser("bob")).containsExactly(shared);
        store.save(shared.withMembers(List.of()));
        assertThat(store.findForUser("bob")).isEmpty();
        assertThat(config.mysqlItineraries(jdbc, mapper, tx).findById(value.id())).isPresent();
        assertThat(store.findAll()).hasSize(1);
        store.delete(value.id());
        assertThat(store.findById(value.id())).isEmpty();
    }

    @Test
    void legacyColumnsSupportOwnerDeletionAndPreserveOtherTrips() {
        for (String table :
                List.of("invitations", "comments", "changelog", "candidates", "votes")) {
            jdbc.execute("ALTER TABLE travel_" + table + " RENAME COLUMN itinerary_id TO scope_id");
        }
        jdbc.execute("ALTER TABLE travel_votes RENAME COLUMN candidate_id TO ref_id");
        jdbc.execute("ALTER TABLE travel_votes RENAME COLUMN voter TO actor");
        jdbc.execute("ALTER TABLE travel_demo_ticket_orders RENAME COLUMN owner TO actor");

        var trips = config.mysqlItineraries(jdbc, mapper, tx);
        var accounts = config.mysqlAccounts(jdbc, mapper);
        var history = config.mysqlCollaboration(jdbc, mapper, tx);
        var decisions = config.mysqlDecisions(jdbc, mapper, tx);
        var invitations = config.mysqlInvitations(jdbc, mapper, tx);
        var writes = new ItineraryWrites(Optional.of(tx));
        var service =
                new ItineraryService(
                        trips,
                        accounts,
                        new PersistenceChangeLogRecorder(history),
                        decisions,
                        history,
                        writes);
        var workflow = new InvitationService(invitations, trips, accounts, service, writes);
        var trip = Itinerary.create("owner", "旧版行程", null);
        trips.save(trip);
        history.addChange(ChangeEntry.of(trip.id(), "owner", "PLAN", "test", 1, Instant.now()));
        invitations.save(Invitation.create(trip.id(), "owner", "guest", Set.of(Section.DAILY)));
        decisions.saveVote(Vote.create(trip.id(), "first", "owner", VoteChoice.SUPPORT));
        decisions.saveVote(Vote.create("other", "second", "owner", VoteChoice.OPPOSE));
        assertThat(history.findChanges(trip.id(), 10)).hasSize(1);
        assertThat(invitations.findByItinerary(trip.id())).hasSize(1);
        assertThat(decisions.findVote("first", "owner")).isPresent();
        assertThat(config.mysqlOrders(jdbc, mapper).findByOwner("owner")).isEmpty();

        workflow.deleteItinerary(trip.id(), "owner");
        assertThat(trips.findById(trip.id())).isEmpty();
        assertThat(history.findChanges(trip.id(), 10)).isEmpty();
        assertThat(decisions.findVotes(trip.id())).isEmpty();
        assertThat(decisions.findVotes("other")).hasSize(1);
    }

    @Test
    void votesReplaceAndPurgeOnlyTargetItinerary() {
        var store = config.mysqlDecisions(jdbc, mapper, tx);
        var vote = Vote.create("trip", "candidate", "alice", VoteChoice.SUPPORT);
        store.saveVote(vote);
        store.saveVote(vote.withChoice(VoteChoice.OPPOSE));
        store.saveVote(Vote.create("other", "other-candidate", "alice", VoteChoice.SUPPORT));
        assertThat(store.findVotes("trip")).hasSize(1);
        assertThat(store.findVote("candidate", "alice").orElseThrow().choice())
                .isEqualTo(VoteChoice.OPPOSE);
        store.deleteCandidate("trip", "candidate");
        assertThat(store.findVotes("trip")).isEmpty();
        assertThat(store.findVotes("other")).hasSize(1);
        store.purge("other");
        assertThat(store.findVotes("other")).isEmpty();
    }

    @Test
    void changeRetentionAndVersionTieBreak() {
        var store = config.mysqlCollaboration(jdbc, mapper, tx);
        Instant now = Instant.now();
        for (int i = 0; i < 502; i++) {
            store.addChange(ChangeEntry.of("trip", "alice", "PLAN", "test", i, now));
        }
        assertThat(store.findChanges("trip", 1000)).hasSize(500);
        assertThat(store.findChanges("trip", 1).getFirst().version()).isEqualTo(501);
        store.purge("trip");
        assertThat(store.findChanges("trip", 50)).isEmpty();
    }

    @Test
    void importIsAtomicAndNotRepeated() throws Exception {
        mapper.writeValue(
                directory.resolve("accounts.json").toFile(),
                List.of(new Account("imported", "test-only", List.of())));
        config.importJson(jdbc, mapper, directory.toString(), tx);
        assertThat(config.mysqlAccounts(jdbc, mapper).exists("imported")).isTrue();
        jdbc.update("DELETE FROM travel_accounts");
        config.importJson(jdbc, mapper, directory.toString(), tx);
        assertThat(config.mysqlAccounts(jdbc, mapper).exists("imported")).isFalse();
        assertThat(directory.resolve("accounts.json")).exists();
    }

    @Test
    void failedImportRollsBackAllTables() throws Exception {
        mapper.writeValue(
                directory.resolve("accounts.json").toFile(),
                List.of(new Account("imported", "test-only", List.of())));
        Files.writeString(
                directory.resolve("votes.json"), "[{\"id\":\"duplicate\"},{\"id\":\"duplicate\"}]");
        assertThatThrownBy(() -> config.importJson(jdbc, mapper, directory.toString(), tx))
                .isInstanceOf(RuntimeException.class);
        for (String table : JdbcRecordTable.TABLES) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM travel_" + table, Long.class))
                    .isZero();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM travel_import_history", Long.class))
                .isZero();
    }

    @Test
    void nonemptyImportTargetIsNeverOverwritten() {
        config.mysqlAccounts(jdbc, mapper)
                .createIfAbsent(new Account("existing", "test-only", List.of()));
        assertThatThrownBy(() -> config.importJson(jdbc, mapper, directory.toString(), tx))
                .isInstanceOf(IllegalStateException.class);
        assertThat(config.mysqlAccounts(jdbc, mapper).exists("existing")).isTrue();
    }

    @Test
    void missingImportSourceDoesNotMarkCompleted() {
        assertThatThrownBy(() -> config.importJson(jdbc, mapper, directory.toString(), tx))
                .isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM travel_import_history", Long.class))
                .isZero();
    }

    @Test
    void invitationBatchRollsBackOnFailure() {
        var store = config.mysqlInvitations(jdbc, mapper, tx);
        var invitation =
                com.travelassistant.server.domain.invitation.Invitation.create(
                        "trip", "alice", "bob", java.util.Set.of());
        store.save(invitation);
        assertThat(store.findByItinerary("trip")).containsExactly(invitation);
        var batch = java.util.Arrays.asList(invitation.accept(), null);
        assertThatThrownBy(() -> store.saveAll(batch)).isInstanceOf(RuntimeException.class);
        assertThat(store.findById(invitation.id()).orElseThrow().isPending()).isTrue();
    }

    @Test
    void commentsAndOrdersAreScoped() {
        var comments = config.mysqlCollaboration(jdbc, mapper, tx);
        var comment =
                com.travelassistant.server.domain.collaboration.Comment.create(
                        "trip", "alice", "中文留言");
        comments.addComment(comment);
        assertThat(comments.findComments("trip")).containsExactly(comment);
        assertThat(comments.findComments("other")).isEmpty();
        var orders = config.mysqlOrders(jdbc, mapper);
        Instant now = Instant.now();
        var order =
                new com.travelassistant.server.domain.ticket.DemoTicketOrder(
                        "order",
                        "alice",
                        "attraction",
                        "景点",
                        "demo",
                        "演示",
                        1,
                        new java.math.BigDecimal("10.50"),
                        "CREATED",
                        "UNPAID",
                        "NONE",
                        null,
                        null,
                        null,
                        now,
                        now.plusSeconds(600),
                        now,
                        "演示订单");
        orders.save(order);
        orders.save(order);
        assertThat(orders.find("order")).contains(order);
        assertThat(orders.findByOwner("alice")).containsExactly(order);
        assertThat(orders.findByOwner("bob")).isEmpty();
    }

    @Test
    void defaultMysqlConfigurationLoadsCredentialsAndPoolSettings() throws Exception {
        try (var context =
                new org.springframework.boot.builder.SpringApplicationBuilder(
                                MysqlPersistenceConfiguration.class)
                        .web(org.springframework.boot.WebApplicationType.NONE)
                        .lazyInitialization(true)
                        .run("--spring.profiles.active=config-verification")) {
            var pool = context.getBean(HikariDataSource.class);
            assertThat(context.getEnvironment().getProperty("travel.persistence"))
                    .isEqualTo("mysql");
            assertThat(pool.getUsername()).isNotNull();
            assertThat(pool.getPassword()).isNotNull();
            assertThat(pool.getJdbcUrl())
                    .startsWith("jdbc:mysql://localhost:3306/travel_assistant");
            assertThat(pool.getMaximumPoolSize()).isEqualTo(5);
            assertThat(pool.isRunning()).isFalse(); // 配置验证不连接实际业务数据库。
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MYSQL_TEST_URL", matches = ".+")
    void realMysqlSchemaAndRoundTrip() {
        // URL 必须指向专用空测试库；不借用应用凭据或业务库。
        try (var real =
                config.mysqlDataSource(
                        System.getenv("MYSQL_TEST_URL"),
                        System.getenv("MYSQL_TEST_USER"),
                        System.getenv("MYSQL_TEST_PASSWORD"))) {
            var realJdbc = config.mysqlJdbc(real, mapper, directory.toString(), false);
            var accounts = config.mysqlAccounts(realJdbc, mapper);
            String name = "test-" + UUID.randomUUID();
            try {
                assertThat(accounts.createIfAbsent(new Account(name, "test-only", List.of())))
                        .isTrue();
                assertThat(accounts.findByUsername(name)).isPresent();
                assertThat(accounts.createIfAbsent(new Account(name, "test-only", List.of())))
                        .isFalse();
                var transaction = new TransactionTemplate(new DataSourceTransactionManager(real));
                var trips = config.mysqlItineraries(realJdbc, mapper, transaction);
                var trip = Itinerary.create(name, "测试行程", null);
                try {
                    trips.save(trip);
                    var shared =
                            trip.withMembers(
                                    List.of(
                                            new com.travelassistant.server.domain.itinerary.Member(
                                                    "test-member",
                                                    java.util.Set.of(
                                                            com.travelassistant.server.domain
                                                                    .itinerary.Section.DAILY))));
                    trips.saveVersioned(shared, trip.version());
                    assertThat(trips.findForUser("test-member"))
                            .extracting(Itinerary::id, Itinerary::version)
                            .containsExactly(
                                    org.assertj.core.groups.Tuple.tuple(
                                            shared.id(), shared.version()));
                    assertThatThrownBy(() -> trips.saveVersioned(trip, trip.version()))
                            .isInstanceOf(
                                    com.travelassistant.server.service.itinerary
                                            .VersionConflictException.class);
                    var history = config.mysqlCollaboration(realJdbc, mapper, transaction);
                    var decisions = config.mysqlDecisions(realJdbc, mapper, transaction);
                    var writes = new ItineraryWrites(Optional.of(transaction));
                    var service =
                            new ItineraryService(
                                    trips,
                                    accounts,
                                    new PersistenceChangeLogRecorder(history),
                                    decisions,
                                    history,
                                    writes);
                    var invitations = config.mysqlInvitations(realJdbc, mapper, transaction);
                    history.addChange(
                            ChangeEntry.of(trip.id(), name, "PLAN", "test", 1, Instant.now()));
                    assertThat(history.findChanges(trip.id(), 10)).hasSize(1);
                    new InvitationService(invitations, trips, accounts, service, writes)
                            .deleteItinerary(trip.id(), name);
                    assertThat(trips.findById(trip.id())).isEmpty();
                    assertThat(history.findChanges(trip.id(), 10)).isEmpty();
                } finally {
                    trips.delete(trip.id());
                }
            } finally {
                realJdbc.update("DELETE FROM travel_accounts WHERE id = ?", name);
            }
        }
    }

    @Test
    void cancellingInvitationsFailsAfterDeleteRestoresTrip() {
        var trips = config.mysqlItineraries(jdbc, mapper, tx);
        var trip = Itinerary.create("owner", "示例行程", null);
        trips.save(trip);
        var invitations = config.mysqlInvitations(jdbc, mapper, tx);
        var invitation =
                invitations.save(
                        Invitation.create(trip.id(), "owner", "guest", Set.of(Section.DAILY)));
        var failing = spy(invitations);
        doAnswer(
                        call -> {
                            invitations.saveAll(call.getArgument(0));
                            throw new IllegalStateException("模拟取消邀请后故障");
                        })
                .when(failing)
                .saveAll(any());
        var writes = new ItineraryWrites(Optional.of(tx));
        var collaboration = config.mysqlCollaboration(jdbc, mapper, tx);
        var accounts = config.mysqlAccounts(jdbc, mapper);
        var service =
                new ItineraryService(
                        trips,
                        accounts,
                        new PersistenceChangeLogRecorder(collaboration),
                        config.mysqlDecisions(jdbc, mapper, tx),
                        collaboration,
                        writes);
        var workflow = new InvitationService(failing, trips, accounts, service, writes);
        assertThatThrownBy(() -> workflow.deleteItinerary(trip.id(), "owner"))
                .hasMessage("模拟取消邀请后故障");
        assertThat(trips.findById(trip.id())).contains(trip);
        assertThat(invitations.findById(invitation.id())).contains(invitation);
    }

    @Test
    void failureAfterMembershipAndInvitationWritesRollsBackBoth() {
        var trips = config.mysqlItineraries(jdbc, mapper, tx);
        var trip = Itinerary.create("owner", "示例行程", null);
        trips.save(trip);
        var invitations = config.mysqlInvitations(jdbc, mapper, tx);
        var invitation =
                invitations.save(
                        Invitation.create(trip.id(), "owner", "guest", Set.of(Section.DAILY)));
        var failing = spy(invitations);
        doAnswer(
                        call -> {
                            invitations.save(call.getArgument(0));
                            throw new IllegalStateException("模拟邀请落库后的故障");
                        })
                .when(failing)
                .save(any());
        var writes = new ItineraryWrites(Optional.of(tx));
        var collaboration = config.mysqlCollaboration(jdbc, mapper, tx);
        var accounts = config.mysqlAccounts(jdbc, mapper);
        // H2 不支持 MySQL 的版本比较表达式，此处仅替代条件更新，写入与成员索引仍走真实 JDBC。
        var versioned = spy(trips);
        doAnswer(
                        call -> {
                            trips.save(call.getArgument(0));
                            return null;
                        })
                .when(versioned)
                .saveVersioned(any(), anyLong());
        var service =
                new ItineraryService(
                        versioned,
                        accounts,
                        new PersistenceChangeLogRecorder(collaboration),
                        config.mysqlDecisions(jdbc, mapper, tx),
                        collaboration,
                        writes);
        var workflow = new InvitationService(failing, trips, accounts, service, writes);
        assertThatThrownBy(() -> workflow.accept(invitation.id(), "guest"))
                .hasMessage("模拟邀请落库后的故障");
        assertThat(trips.findById(trip.id())).contains(trip);
        assertThat(trips.findForUser("guest")).isEmpty();
        assertThat(invitations.findById(invitation.id())).contains(invitation);
        assertThat(collaboration.findChanges(trip.id(), 10)).isEmpty();
        new InvitationService(invitations, trips, accounts, service, writes)
                .accept(invitation.id(), "guest");
        assertThat(trips.findForUser("guest")).hasSize(1);
        assertThat(invitations.findById(invitation.id()).orElseThrow().isPending()).isFalse();
        assertThat(collaboration.findChanges(trip.id(), 10)).hasSize(1);
    }

    @Test
    void failedChangeLogRollsBackOnlyItsSavepoint() {
        var trips = config.mysqlItineraries(jdbc, mapper, tx);
        var trip = Itinerary.create("owner", "示例行程", null);
        var recorder =
                new PersistenceChangeLogRecorder(config.mysqlCollaboration(jdbc, mapper, tx));
        // 旧记录无法反序列化，触发新增记录之后的裁剪失败。
        jdbc.update(
                "INSERT INTO travel_changelog(id,itinerary_id,payload) VALUES (?,?,?)",
                "invalid",
                trip.id(),
                "{");
        tx.executeWithoutResult(
                status -> {
                    trips.save(trip);
                    recorder.record(trip.id(), "owner", "ITINERARY", "示例", trip.version());
                });
        assertThat(trips.findById(trip.id())).contains(trip);
        assertThat(jdbc.queryForList("SELECT id FROM travel_changelog", String.class))
                .containsExactly("invalid");
    }

    @Test
    void wishesAreIdempotentAndPrivate() {
        jdbc.execute(
                "CREATE TABLE travel_wishes(id BIGINT AUTO_INCREMENT PRIMARY KEY, owner VARCHAR(191), city VARCHAR(100), name VARCHAR(255), tag VARCHAR(120), description TEXT, image VARCHAR(512), UNIQUE(owner,city,name))");
        var wishes = new WishController(new MysqlWishStore(jdbc));
        var place = new WishStore.Place("武汉", "黄鹤楼", "历史人文", null, null);
        wishes.save(() -> "alice", place);
        wishes.save(() -> "alice", place);
        assertThat(wishes.list(() -> "bob")).isEmpty();
        wishes.remove(() -> "bob", "武汉", "黄鹤楼");
        assertThat(wishes.list(() -> "alice")).containsExactly(place);
        wishes.remove(() -> "alice", "武汉", "黄鹤楼");
        assertThat(wishes.list(() -> "alice")).isEmpty();
    }
}
