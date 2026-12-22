package com.travelassistant.server.attraction;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.travelassistant.server.repository.AttractionStore;
import com.travelassistant.server.service.agent.PlanningTools;
import com.travelassistant.server.service.attraction.AttractionService;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class WuhanQualityTest {
    @Test
    void undatedIntercityDraftKeepsNearbyStopsTogether() throws Exception {
        var mapper = new ObjectMapper();
        var store = new AttractionStore(mapper, "../data/attractions_index.json");
        store.load();
        var service =
                new com.travelassistant.server.service.agent.PlanningService(
                        new PlanningTools(new AttractionService(store), null, null, null), null);
        var request =
                mapper.readValue(
                        """
                {"destination":"武汉","days":3,"travelers":2,"details":{"origin":"黄石"}}
                """,
                        com.travelassistant.server.service.agent.PlanningRequest.class);
        var draft = service.planFacts(request);
        assertThat(draft.dailySchedules()).hasSize(3);
        assertThat(draft.dailySchedules().getFirst().items())
                .anyMatch(i -> i.name().endsWith("江滩"));
        assertThat(draft.dailySchedules().getLast().items())
                .noneMatch(i -> i.name().endsWith("博物馆"));
        assertThat(draft.dailySchedules().get(1).items())
                .extracting(i -> i.name())
                .containsExactlyInAnyOrder("江汉关博物馆", "江汉路步行街");
        assertThat(draft.dailySchedules().getLast().items())
                .noneMatch(i -> i.name().equals("武汉欢乐谷"));
        assertThat(
                        draft.checks().stream()
                                .filter(c -> c.code().equals("CONNECTION_UNVERIFIED"))
                                .map(c -> c.message()))
                .doesNotHaveDuplicates();
        assertThat(draft.dailySchedules()).allMatch(day -> day.date() == null);
    }

    @Test
    void automaticSelectionUsesReviewedRecordsWithoutHidingNamedPlaces() {
        Path index = Path.of("data/attractions_index.json");
        if (!Files.exists(index)) {
            index = Path.of("..").resolve(index);
        }
        var store = new AttractionStore(new ObjectMapper(), index.toString());
        store.load();
        var core = store.curatedForCity("武汉").orElseThrow();
        assertThat(core)
                .hasSizeGreaterThanOrEqualTo(100)
                .allSatisfy(
                        a -> {
                            assertThat(a.ticketStatus()).isEqualTo("verified");
                            assertThat(a.openTimeStatus()).isEqualTo("verified");
                            assertThat(a.address()).isNotBlank();
                            assertThat(a.description()).isNotBlank();
                        });
        assertThat(store.curatedForCity("武汉市")).contains(core);
        assertThat(store.curatedForCity("北京")).isEmpty();
        var exam = store.findByNameInCity("武汉市公安局交通管理局车辆管理所江南考场", "武汉");
        assertThat(exam).isNotEmpty();
        assertThat(core).doesNotContainAnyElementsOf(exam);
        var tools = new PlanningTools(new AttractionService(store), null, null, null);
        var result = tools.searchByCity("武汉", 50);
        assertThat(result.ok()).isTrue();
        assertThat(result.value()).isNotEmpty().isSubsetOf(core);
        assertThat(tools.searchLive("武汉", 5).value()).isEmpty();
    }
}
