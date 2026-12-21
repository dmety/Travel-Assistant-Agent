package com.travelassistant.server.domain.collaboration;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;

/**
 * 一条修改记录：谁、在什么时候、改了哪个板块、改成了什么（V2 第 4 节）。
 *
 * <p>由服务端在写操作成功后自动产生，**不接受客户端提交**。让客户端自报修改内容， 等于让被审计的人自己写审计日志。
 *
 * @param section 板块代码（{@code PLAN}/{@code DAILY}/{@code TRANSPORT}/{@code LODGING}/ {@code
 *     EXPENSE}/{@code MEMBER}/{@code COMMENT}），稳定值，供前端筛选
 * @param summary 中文摘要，说明本次改了什么
 * @param version 本次写入后的行程版本号
 */
public record ChangeEntry(
        @JsonProperty("id") String id,
        @JsonProperty("itineraryId") String itineraryId,
        @JsonProperty("actor") String actor,
        @JsonProperty("at") Instant at,
        @JsonProperty("section") String section,
        @JsonProperty("summary") String summary,
        @JsonProperty("version") long version,
        @JsonProperty("content") RevisionContent content) {

    /** 只保存可恢复的业务内容，成员权限和归档状态不随历史恢复。 */
    public record RevisionContent(
            com.travelassistant.server.domain.itinerary.Plan plan,
            java.util.List<com.travelassistant.server.domain.itinerary.DailySchedule>
                    dailySchedules,
            java.util.List<com.travelassistant.server.domain.itinerary.Transport> transports,
            java.util.List<com.travelassistant.server.domain.itinerary.Lodging> lodgings,
            java.util.List<com.travelassistant.server.domain.itinerary.Expense> expenses) {
        public static RevisionContent from(
                com.travelassistant.server.domain.itinerary.Itinerary it) {
            return new RevisionContent(
                    it.plan(), it.dailySchedules(), it.transports(), it.lodgings(), it.expenses());
        }
    }

    public ChangeEntry(
            String id,
            String itineraryId,
            String actor,
            Instant at,
            String section,
            String summary,
            long version) {
        this(id, itineraryId, actor, at, section, summary, version, null);
    }

    public ChangeEntry withContent(RevisionContent snapshot) {
        return new ChangeEntry(id, itineraryId, actor, at, section, summary, version, snapshot);
    }

    @JsonCreator
    public ChangeEntry {}

    public static ChangeEntry of(
            String itineraryId, String actor, String section, String summary, long version) {
        return of(itineraryId, actor, section, summary, version, Instant.now());
    }

    /**
     * 指定时间戳的构造方式，供测试把「同一时刻连续写两次」做成确定性场景。
     *
     * <p>不引入这个重载时，验证排序规则只能靠「能不能刚好撞上同一毫秒」—— 那既不可复现，也说不清失败到底是排序写错还是时钟走快了。
     */
    public static ChangeEntry of(
            String itineraryId,
            String actor,
            String section,
            String summary,
            long version,
            Instant at) {
        return of(UUID.randomUUID().toString(), itineraryId, actor, section, summary, version, at);
    }

    public static ChangeEntry of(
            String id,
            String itineraryId,
            String actor,
            String section,
            String summary,
            long version,
            Instant at) {
        return new ChangeEntry(id, itineraryId, actor, at, section, summary, version);
    }
}
