package com.travelassistant.server.service.collaboration;

import com.travelassistant.server.domain.collaboration.ChangeEntry;
import com.travelassistant.server.repository.CollaborationStore;
import com.travelassistant.server.repository.RecordIds;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 修改记录的落盘实现。
 *
 * <p>追加记录失败时只记警告。MySQL 在保存点内写记录，让主事务仍能提交本次编辑。
 */
@Component
public class PersistenceChangeLogRecorder implements ChangeLogRecorder {
    private RecordIds ids = () -> java.util.UUID.randomUUID().toString();

    @org.springframework.beans.factory.annotation.Autowired
    void setRecordIds(RecordIds ids) {
        this.ids = ids;
    }

    private static final Logger log = LoggerFactory.getLogger(PersistenceChangeLogRecorder.class);

    private final CollaborationStore store;
    private final Clock clock;
    private com.travelassistant.server.repository.ItineraryStore itineraries;

    @Autowired
    void setItineraryStore(com.travelassistant.server.repository.ItineraryStore itineraries) {
        this.itineraries = itineraries;
    }

    /**
     * 生产用构造器：时钟取系统 UTC。
     *
     * <p>时钟做成可注入的，是为了让「同一时刻连续写两条」这种边界变成可以确定性构造的场景。 排序规则（时间相同时按版本号倒序）不能只靠偶尔撞上同毫秒来验证——那既不可复现，
     * 失败时也分不清是排序写错还是时钟恰好走快了一格。
     */
    @Autowired
    public PersistenceChangeLogRecorder(CollaborationStore store) {
        this(store, Clock.systemUTC());
    }

    /** 测试用构造器：可传入 {@link Clock#fixed} 等受控时钟。 */
    public PersistenceChangeLogRecorder(CollaborationStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Override
    public void record(
            String itineraryId, String actor, String section, String summary, long version) {
        // 修改日志独立写入。写入失败只记警告，不撤销已保存的行程。
        try {
            ChangeEntry entry =
                    ChangeEntry.of(
                            ids.next(),
                            itineraryId,
                            actor,
                            section,
                            summary,
                            version,
                            clock.instant());
            if (itineraries != null) {
                var current = itineraries.findById(itineraryId);
                if (current.isPresent() && current.get().version() == version) {
                    entry = entry.withContent(ChangeEntry.RevisionContent.from(current.get()));
                }
            }
            store.addChange(entry);
        } catch (RuntimeException e) {
            log.warn("写入修改记录失败（行程 {}，板块 {}）：{}", itineraryId, section, e.getMessage());
        }
    }

    @Override
    public void purge(String itineraryId) {
        try {
            store.purge(itineraryId);
        } catch (RuntimeException e) {
            log.warn("清理修改记录失败（行程 {}）：{}", itineraryId, e.getMessage());
        }
    }
}
