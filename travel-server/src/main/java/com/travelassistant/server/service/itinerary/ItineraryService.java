package com.travelassistant.server.service.itinerary;

import com.travelassistant.server.domain.collaboration.Comment;
import com.travelassistant.server.domain.itinerary.DailyActivity;
import com.travelassistant.server.domain.itinerary.DailySchedule;
import com.travelassistant.server.domain.itinerary.Expense;
import com.travelassistant.server.domain.itinerary.Itinerary;
import com.travelassistant.server.domain.itinerary.Lodging;
import com.travelassistant.server.domain.itinerary.Member;
import com.travelassistant.server.domain.itinerary.Plan;
import com.travelassistant.server.domain.itinerary.Section;
import com.travelassistant.server.domain.itinerary.Transport;
import com.travelassistant.server.repository.AccountStore;
import com.travelassistant.server.repository.CollaborationStore;
import com.travelassistant.server.repository.DecisionStore;
import com.travelassistant.server.repository.ItineraryStore;
import com.travelassistant.server.repository.RecordIds;
import com.travelassistant.server.service.collaboration.ChangeLogRecorder;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Service;

/**
 * 行程用例：归属/板块权限校验、乐观锁版本控制、服务端 JSON 持久化。
 *
 * <p>并发安全：所有写操作都在「按行程 id 分片」的锁内完成「读取 → 校验版本 → 写入」， 使三段操作成为原子动作。此前版本校验发生在 {@link
 * ItineraryStore#save} 的锁之外， 多个同版本请求可同时通过校验，导致后写覆盖前写（缺陷 D-6）。
 */
@Service
public class ItineraryService {
    private RecordIds ids = () -> UUID.randomUUID().toString();

    @org.springframework.beans.factory.annotation.Autowired
    void setRecordIds(RecordIds ids) {
        this.ids = ids;
    }

    private final ItineraryWrites writes;

    private final ItineraryStore store;
    private final AccountStore accounts;
    private final ChangeLogRecorder changeLog;
    private final DecisionStore decisions;
    private final CollaborationStore collaboration;

    public ItineraryService(
            ItineraryStore store,
            AccountStore accounts,
            ChangeLogRecorder changeLog,
            DecisionStore decisions,
            CollaborationStore collaboration) {
        this(
                store,
                accounts,
                changeLog,
                decisions,
                collaboration,
                new ItineraryWrites(java.util.Optional.empty()));
    }

    @org.springframework.beans.factory.annotation.Autowired
    public ItineraryService(
            ItineraryStore store,
            AccountStore accounts,
            ChangeLogRecorder changeLog,
            DecisionStore decisions,
            CollaborationStore collaboration,
            ItineraryWrites writes) {
        this.writes = writes;
        this.store = store;
        this.accounts = accounts;
        this.changeLog = changeLog;
        this.decisions = decisions;
        this.collaboration = collaboration;
    }

    // ---- 行程级 ----

    public Itinerary create(String owner, String title, Plan plan) {
        if (title == null || title.isBlank()) {
            throw new InvalidItineraryException("行程标题不能为空");
        }
        ItineraryValidation.validatePlanPeriod(plan);
        Itinerary it = Itinerary.create(ids.next(), owner, title.trim(), plan);
        return writes.execute(
                it.id(),
                () -> {
                    store.save(it);
                    changeLog.record(
                            it.id(), owner, "ITINERARY", "创建行程「" + it.title() + "」", it.version());
                    return it;
                });
    }

    /** 恢复历史业务内容，保留当前成员、权限和归档状态，并产生新版本。 */
    public Itinerary restore(String id, String user, long revision, long expectedVersion) {
        return writes.execute(
                id,
                () -> {
                    Itinerary current = requireExists(id);
                    requireOwner(current, user);
                    requireNotArchived(current);
                    checkVersion(current, expectedVersion);
                    var entry =
                            collaboration
                                    .findChanges(id, CollaborationStore.MAX_CHANGES_PER_ITINERARY)
                                    .stream()
                                    .filter(c -> c.version() == revision && c.content() != null)
                                    .findFirst()
                                    .orElseThrow(
                                            () -> new InvalidItineraryException("该版本没有可恢复的内容"));
                    var content = entry.content();
                    ItineraryValidation.validatePlanPeriod(content.plan());
                    var daily = ItineraryEdits.prepareDaily(current, content.dailySchedules());
                    var restored =
                            new Itinerary(
                                    current.id(),
                                    current.owner(),
                                    current.title(),
                                    current.version() + 1,
                                    current.createdAt(),
                                    java.time.Instant.now(),
                                    current.members(),
                                    content.plan(),
                                    daily,
                                    content.transports(),
                                    content.lodgings(),
                                    content.expenses(),
                                    current.archived(),
                                    current.archivedAt());
                    store.saveVersioned(restored, expectedVersion);
                    changeLog.record(id, user, "RESTORE", "恢复版本 v" + revision, restored.version());
                    return restored;
                });
    }

    /** 在首次写入前校验完整安排；同一用户的重试键复用同一行程。 */
    public Itinerary createWithDaily(
            String owner, String title, Plan plan, List<DailySchedule> daily, String requestKey) {
        if (title == null || title.isBlank()) {
            throw new InvalidItineraryException("行程标题不能为空");
        }
        ItineraryValidation.validatePlanPeriod(plan);
        String id;
        if (requestKey == null || requestKey.isBlank()) {
            id = ids.next();
        } else {
            try {
                java.util.UUID.fromString(requestKey);
            } catch (IllegalArgumentException e) {
                throw new InvalidItineraryException("保存请求编号无效");
            }
            id =
                    java.util
                            .UUID
                            .nameUUIDFromBytes(
                                    (owner + ":" + requestKey)
                                            .getBytes(java.nio.charset.StandardCharsets.UTF_8))
                            .toString();
        }
        return writes.execute(
                id,
                () -> {
                    var existing = store.findById(id);
                    if (existing.isPresent()) {
                        if (!existing.get().owner().equals(owner)) {
                            throw new ItineraryForbiddenException();
                        }
                        return existing.get();
                    }
                    Itinerary initial = Itinerary.create(id, owner, title.trim(), plan);
                    List<DailySchedule> filled = ItineraryEdits.prepareDaily(initial, daily);
                    Itinerary result =
                            new Itinerary(
                                    initial.id(),
                                    initial.owner(),
                                    initial.title(),
                                    initial.version(),
                                    initial.createdAt(),
                                    initial.updatedAt(),
                                    initial.members(),
                                    initial.plan(),
                                    filled,
                                    initial.transports(),
                                    initial.lodgings(),
                                    initial.expenses(),
                                    initial.archived(),
                                    initial.archivedAt());
                    store.save(result);
                    changeLog.record(
                            id,
                            owner,
                            "ITINERARY",
                            "创建行程「" + result.title() + "」",
                            result.version());
                    return result;
                });
    }

    public List<Itinerary> listForUser(String user) {
        return listForUser(user, null);
    }

    /**
     * 列出可见行程。
     *
     * @param archived {@code null} 表示不过滤（归档与未归档都返回，这是默认行为， 避免老客户端升级后「行程凭空消失」）；{@code true} 只看归档；
     *     {@code false} 只看未归档
     */
    public List<Itinerary> listForUser(String user, Boolean archived) {
        return store.findForUser(user).stream()
                .filter(it -> isParticipant(it, user))
                .filter(it -> archived == null || it.archived() == archived)
                .toList();
    }

    public Itinerary get(String id, String user) {
        Itinerary it = requireExists(id);
        requireView(it, user);
        return it;
    }

    public void delete(String id, String user) {
        writes.execute(
                id,
                () -> {
                    Itinerary it = requireExists(id);
                    requireOwner(it, user);
                    store.delete(id);
                    // 行程没了，指向它的留言、修改记录、候选与选票也不该留着
                    changeLog.purge(id);
                    decisions.purge(id);
                    return null;
                });
    }

    /**
     * 归档行程（V3 第 4 节）。仅创建者可操作。
     *
     * <p>归档不是删除：数据全部保留，只是变成只读，并且默认不出现在「进行中」列表里。 是否允许重复归档保持幂等——已经是归档状态时直接返回，不涨版本号，
     * 免得用户连点两次就因为版本冲突报错。
     */
    public Itinerary archive(String id, String user) {
        return setArchived(id, user, true);
    }

    /** 取消归档，恢复可编辑。仅创建者可操作；未归档时幂等返回。 */
    public Itinerary unarchive(String id, String user) {
        return setArchived(id, user, false);
    }

    private Itinerary setArchived(String id, String user, boolean archived) {
        return writes.execute(
                id,
                () -> {
                    Itinerary current = requireExists(id);
                    requireOwner(current, user);
                    if (current.archived() == archived) {
                        return current;
                    }
                    return saveChange(
                            id,
                            current.version(),
                            current.withArchived(archived),
                            user,
                            "ARCHIVE",
                            archived ? "归档行程（转为只读）" : "取消归档，恢复可编辑");
                });
    }

    // ---- 板块级（细粒度权限 + 版本） ----

    public Plan getPlan(String id, String user) {
        return get(id, user).plan();
    }

    public Itinerary updatePlan(String id, String user, Plan plan, long version) {
        return editSection(
                id, user, version, Section.PLAN, current -> ItineraryEdits.plan(current, plan));
    }

    public List<DailySchedule> getDaily(String id, String user) {
        return get(id, user).dailySchedules();
    }

    public Itinerary updateDaily(String id, String user, List<DailySchedule> daily, long version) {
        return editSection(
                id, user, version, Section.DAILY, current -> ItineraryEdits.daily(current, daily));
    }

    public List<Transport> getTransports(String id, String user) {
        return get(id, user).transports();
    }

    public Itinerary updateTransports(
            String id, String user, List<Transport> transports, long version) {
        return editSection(
                id,
                user,
                version,
                Section.TRANSPORT,
                current -> ItineraryEdits.transports(current, transports));
    }

    public List<Lodging> getLodgings(String id, String user) {
        return get(id, user).lodgings();
    }

    public Itinerary updateLodgings(String id, String user, List<Lodging> lodgings, long version) {
        return editSection(
                id,
                user,
                version,
                Section.LODGING,
                current -> ItineraryEdits.lodgings(current, lodgings));
    }

    public List<Expense> getExpenses(String id, String user) {
        return get(id, user).expenses();
    }

    public Itinerary appendExpense(String id, String user, Expense expense, long version) {
        if (expense == null) {
            throw new InvalidItineraryException("费用不能为空");
        }
        return editSection(
                id,
                user,
                version,
                Section.EXPENSE,
                current -> ItineraryEdits.appendExpense(current, expense));
    }

    public Itinerary deleteExpense(String id, String user, String expenseId, long version) {
        return editSection(
                id,
                user,
                version,
                Section.EXPENSE,
                current -> ItineraryEdits.deleteExpense(current, expenseId));
    }

    public Itinerary updateExpenses(String id, String user, List<Expense> expenses, long version) {
        return editSection(
                id,
                user,
                version,
                Section.EXPENSE,
                current -> ItineraryEdits.expenses(current, expenses));
    }

    /**
     * 把一项安排追加到指定日期的每日安排里（V3「确认候选」与客户端手工登记共用）。
     *
     * <p>只追加、不替换：整份 {@code PUT /daily} 适合表单编辑，而「确认一个候选景点」 只需要往某天里加一条。分开发是为了避免为了加一条安排，客户端得先把整份日程读出来、
     * 改完再整体回写——那是最容易覆盖别人改动的方式。
     *
     * @param date 目标日期；为 {@code null} 时抛业务异常
     */
    public Itinerary appendActivity(
            String id,
            String user,
            LocalDate date,
            String title,
            String location,
            String note,
            long version) {
        return appendActivity(id, user, date, title, location, note, null, null, version);
    }

    public Itinerary appendActivity(
            String id,
            String user,
            LocalDate date,
            String title,
            String location,
            String note,
            java.time.LocalTime startTime,
            java.time.LocalTime endTime,
            long version) {
        if (startTime != null && endTime != null && endTime.isBefore(startTime)) {
            throw new InvalidItineraryException("结束时间不能早于开始时间");
        }
        if (date == null) {
            throw new InvalidItineraryException("请指定加入哪一天（date 不能为空）");
        }
        if (title == null || title.isBlank()) {
            throw new InvalidItineraryException("安排名称不能为空");
        }
        return editSection(
                id,
                user,
                version,
                Section.DAILY,
                current ->
                        ItineraryEdits.appendActivity(
                                current,
                                date,
                                new DailyActivity(
                                        UUID.randomUUID().toString(),
                                        null,
                                        title.strip(),
                                        location,
                                        note,
                                        startTime,
                                        endTime)));
    }

    /** 更新同一活动的自报登记，始终由服务端写来源与时间。 */
    public Itinerary recordTicket(
            String id,
            String user,
            String activityId,
            com.travelassistant.server.domain.itinerary.TicketRecord input,
            long version) {
        return editSection(
                id,
                user,
                version,
                Section.DAILY,
                current -> ItineraryEdits.recordTicket(current, activityId, input));
    }

    // ---- 成员管理（仅 owner） ----
    public List<Member> getMembers(String id, String user) {
        return get(id, user).members();
    }

    public Itinerary addMember(
            String id,
            String ownerUser,
            String memberUser,
            Set<Section> editSections,
            long version) {
        return editMembers(
                id,
                ownerUser,
                version,
                it -> {
                    String name = memberUser == null ? "" : memberUser.trim();
                    if (name.isEmpty()) {
                        throw new InvalidItineraryException("成员用户名不能为空");
                    }
                    if (!accounts.exists(name)) {
                        throw new InvalidItineraryException("用户不存在：" + name + "（只能邀请已注册用户）");
                    }
                    List<Member> members = new ArrayList<>(it.members());
                    members.removeIf(m -> m.username().equals(name));
                    members.add(new Member(name, editSections));
                    return new ItineraryEdits.Change(
                            it.withMembers(members),
                            "添加成员 " + name + "（授权：" + sectionsText(editSections) + "）");
                });
    }

    /**
     * 受邀者接受邀请后加入成员（由 {@code InvitationService} 调用）。
     *
     * <p>这里**不校验版本号**：加入成员是受邀者对邀请的响应，不是与其他人的并发编辑； 若要求版本号，受邀者得先在「我收到的邀请」里拿到行程版本，而创建者随时可能改动，
     * 一步就能成功的事会变成反复冲突。写入仍在行程写锁内完成，版本号照常 +1。
     *
     * <p>幂等：已是成员时只更新授权板块，不重复追加。
     */
    public Itinerary joinAsMember(String id, String user, Set<Section> editSections) {
        return writes.execute(
                id,
                () -> {
                    Itinerary it = requireExists(id);
                    requireNotArchived(it);
                    List<Member> members = new ArrayList<>(it.members());
                    int index = indexOfMember(members, user);
                    Member target = new Member(user, editSections);
                    // JSON 模式下邀请状态文件可能写入失败。同一授权重试不能重复生成行程版本。
                    if (index >= 0 && members.get(index).equals(target)) {
                        return it;
                    }
                    if (index >= 0) {
                        members.set(index, target);
                    } else {
                        members.add(target);
                    }
                    return saveChange(
                            id,
                            it.version(),
                            it.withMembers(members),
                            user,
                            "MEMBER",
                            "成员 " + user + " 加入（授权：" + sectionsText(editSections) + "）");
                });
    }

    /**
     * 成员主动退出（需求 §4「成员可主动退出」）。
     *
     * <p>创建者不能退出：行程必须始终有归属人，否则会变成无人可管理、也无人可删除的孤儿数据。 创建者要终止行程应当删除它。
     */
    public void leave(String id, String user) {
        writes.execute(
                id,
                () -> {
                    Itinerary it = requireExists(id);
                    // 非成员先按「成员不存在」拒绝，再谈归档：否则非成员退出一个已归档行程会拿到
                    // 409 + archived，等于替对方确认了「这份行程存在且已定稿」
                    boolean ownerLeaving = it.owner().equals(user);
                    if (!ownerLeaving && indexOfMember(it.members(), user) < 0) {
                        throw new MemberNotFoundException(id, user);
                    }
                    requireNotArchived(it);
                    if (ownerLeaving) {
                        throw new InvalidItineraryException("行程创建者不能退出，如需终止请删除行程");
                    }
                    List<Member> members = new ArrayList<>(it.members());
                    int index = indexOfMember(members, user);
                    members.remove(index);
                    saveChange(
                            id,
                            it.version(),
                            it.withMembers(members),
                            user,
                            "MEMBER",
                            "成员 " + user + " 退出");
                    // 广播给仍在行程里的成员：留言区多一条系统留言，协作面板轮询即可见。
                    // 与修改记录同一口径——旁路数据，不再动版本号。
                    collaboration.addComment(
                            Comment.create(
                                    ids.next(),
                                    id,
                                    user,
                                    "我退出了行程「"
                                            + (it.title() == null || it.title().isBlank()
                                                    ? id
                                                    : it.title())
                                            + "」"));
                    return null;
                });
    }

    public Itinerary updateMember(
            String id,
            String ownerUser,
            String memberUser,
            Set<Section> editSections,
            long version) {
        return editMembers(
                id,
                ownerUser,
                version,
                it -> {
                    List<Member> members = new ArrayList<>(it.members());
                    int index = indexOfMember(members, memberUser);
                    if (index < 0) {
                        throw new MemberNotFoundException(id, memberUser);
                    }
                    members.set(index, new Member(memberUser, editSections));
                    return new ItineraryEdits.Change(
                            it.withMembers(members),
                            "调整成员 " + memberUser + " 的授权（" + sectionsText(editSections) + "）");
                });
    }

    public Itinerary removeMember(String id, String ownerUser, String memberUser, long version) {
        return editMembers(
                id,
                ownerUser,
                version,
                it -> {
                    List<Member> members = new ArrayList<>(it.members());
                    int index = indexOfMember(members, memberUser);
                    if (index < 0) {
                        throw new MemberNotFoundException(id, memberUser);
                    }
                    members.remove(index);
                    return new ItineraryEdits.Change(it.withMembers(members), "移除成员 " + memberUser);
                });
    }

    /** 授权板块的中文描述，用于修改记录。 */
    private String sectionsText(Set<Section> sections) {
        if (sections == null || sections.isEmpty()) {
            return "无";
        }
        List<String> names = new ArrayList<>();
        for (Section s : Section.values()) {
            if (sections.contains(s)) {
                names.add(sectionName(s));
            }
        }
        return names.isEmpty() ? "无" : String.join("、", names);
    }

    private String sectionName(Section s) {
        return switch (s) {
            case PLAN -> "方案";
            case DAILY -> "每日安排";
            case TRANSPORT -> "交通";
            case LODGING -> "住宿";
            case EXPENSE -> "费用";
        };
    }

    private int indexOfMember(List<Member> members, String username) {
        for (int i = 0; i < members.size(); i++) {
            if (members.get(i).username().equals(username)) {
                return i;
            }
        }
        return -1;
    }

    // ---- 权限/版本辅助 ----

    private boolean isParticipant(Itinerary it, String user) {
        if (it.owner().equals(user)) {
            return true;
        }
        return it.members().stream().anyMatch(m -> m.username().equals(user));
    }

    private void requireView(Itinerary it, String user) {
        if (!isParticipant(it, user)) {
            throw new ItineraryForbiddenException();
        }
    }

    /**
     * 板块编辑权限校验。
     *
     * <p>**先判权限，再判归档**。反过来的话，一个与这份行程毫无关系的人提交修改， 会先撞上「已归档」拿到 409 + {@code archived=true}，等于告诉对方「这个
     * id 存在、 而且已经定稿了」——即使只有 403 之外的这一点点差别，也足够用来探测别人的行程状态。 权限先命中时，非成员无论行程处于什么状态都只看到同一个 403，没有可对比的信息。
     *
     * <p>代价是「有权限但没给这个板块」的人拿到 403 而不是 409：他有查看权， 本来就知道这份行程的状态，不构成额外泄露。
     */
    private void requireEdit(Itinerary it, String user, Section section) {
        if (!it.owner().equals(user)) {
            Member m =
                    it.members().stream()
                            .filter(x -> x.username().equals(user))
                            .findFirst()
                            .orElse(null);
            if (m == null || !m.editSections().contains(section)) {
                throw new ItineraryForbiddenException();
            }
        }
        requireNotArchived(it);
    }

    private void requireOwner(Itinerary it, String user) {
        if (!it.owner().equals(user)) {
            throw new ItineraryForbiddenException();
        }
    }

    /**
     * 已归档的行程只读（V3 第 4 节）。
     *
     * <p>放在所有写路径的共同入口上，而不是分散在各控制器里：归档的语义是「这份方案定稿了」， 任何一个板块还能改，这个语义就不成立。要改就先取消归档——那是一次明确的操作。
     */
    private void requireNotArchived(Itinerary it) {
        if (it.archived()) {
            throw new ItineraryArchivedException(it.id());
        }
    }

    private void checkVersion(Itinerary it, long expected) {
        if (it.version() != expected) {
            throw new VersionConflictException(it.version());
        }
    }

    private Itinerary requireExists(String id) {
        return store.findById(id).orElseThrow(() -> new ItineraryNotFoundException(id));
    }

    /** 锁内只读一次行程。权限与归档检查先于版本判断，避免对无权用户暴露状态。 */
    private Itinerary editSection(
            String id,
            String user,
            long version,
            Section section,
            Function<Itinerary, ItineraryEdits.Change> edit) {
        return writes.execute(
                id,
                () -> {
                    Itinerary current = requireExists(id);
                    requireEdit(current, user, section);
                    checkVersion(current, version);
                    var change = edit.apply(current);
                    return saveChange(
                            id, version, change.updated(), user, section.name(), change.summary());
                });
    }

    private Itinerary saveChange(
            String id,
            long expectedVersion,
            Itinerary updated,
            String user,
            String category,
            String summary) {
        store.saveVersioned(updated, expectedVersion);
        changeLog.record(id, user, category, summary, updated.version());
        return updated;
    }

    /** 创建者修改成员时沿用先核对版本、后判断归档的接口约定。接受邀请和主动退出有独立的授权条件。 */
    private Itinerary editMembers(
            String id,
            String owner,
            long version,
            Function<Itinerary, ItineraryEdits.Change> edit) {
        return writes.execute(
                id,
                () -> {
                    Itinerary current = requireExists(id);
                    requireOwner(current, owner);
                    checkVersion(current, version);
                    requireNotArchived(current);
                    var change = edit.apply(current);
                    return saveChange(
                            id, version, change.updated(), owner, "MEMBER", change.summary());
                });
    }
}
