package com.travelassistant.server.service.budget;

import com.travelassistant.server.domain.budget.CheckWarning;
import com.travelassistant.server.domain.budget.ItineraryChecks;
import com.travelassistant.server.domain.itinerary.Itinerary;
import com.travelassistant.server.repository.AttractionStore;
import com.travelassistant.server.service.agent.OpeningHours;
import java.util.ArrayList;
import org.springframework.stereotype.Component;

/** 根据明确匹配的离线证据提示开放时间和预约风险。 */
@Component
public class ScheduleKnowledgeChecks {
    private final AttractionStore attractions;

    public ScheduleKnowledgeChecks(AttractionStore attractions) {
        this.attractions = attractions;
    }

    public ItineraryChecks enrich(Itinerary it, ItineraryChecks base) {
        if (!attractions.available()) {
            return base;
        }
        var warnings = new ArrayList<>(base.warnings());
        String city = it.plan() == null ? null : it.plan().destination();
        for (int i = 0; i < it.dailySchedules().size(); i++) {
            var day = it.dailySchedules().get(i);
            for (int j = 0; j < day.activities().size(); j++) {
                var activity = day.activities().get(j);
                if (activity.title() == null || activity.title().isBlank()) {
                    continue;
                }
                var matches =
                        attractions.findByName(activity.title()).stream()
                                .filter(a -> activity.title().equals(a.name()))
                                .toList();
                if (matches.size() > 1 && city != null) {
                    matches = matches.stream().filter(a -> city.equals(a.city())).toList();
                }
                if (matches.size() != 1) {
                    continue;
                }
                var place = matches.getFirst();
                String field = "dailySchedules[" + i + "].activities[" + j + "]";
                if (activity.startTime() != null
                        && day.date() != null
                        && "verified".equalsIgnoreCase(place.openTimeStatus())
                        && place.openTime() != null) {
                    int start = activity.startTime().toSecondOfDay() / 60;
                    int end =
                            activity.endTime() == null
                                    ? start + 1
                                    : activity.endTime().toSecondOfDay() / 60;
                    int duration = Math.max(1, end - start);
                    Boolean covered =
                            OpeningHours.covers(place.openTime(), day.date(), start, duration);
                    if (Boolean.FALSE.equals(covered)) {
                        warnings.add(
                                new CheckWarning(
                                        "OUTSIDE_OPEN_TIME",
                                        field,
                                        "「"
                                                + place.name()
                                                + "」安排超出知识库记录的开放时段 "
                                                + place.openTime()
                                                + "，请核实当日公告"));
                    }
                }
                if (activity.ticketRecord() == null
                        && ((place.openTime() != null && place.openTime().contains("预约"))
                                || (place.description() != null
                                        && place.description().contains("预约")))) {
                    warnings.add(
                            new CheckWarning(
                                    "RESERVATION_REVIEW",
                                    field,
                                    "「" + place.name() + "」资料提及预约，请核对是否需要提前办理"));
                }
            }
        }
        return new ItineraryChecks(
                base.itineraryId(),
                base.version(),
                warnings.isEmpty(),
                java.util.List.copyOf(warnings));
    }
}
