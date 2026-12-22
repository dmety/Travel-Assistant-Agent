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
    void automaticSelectionUsesReviewedRecordsWithoutHidingNamedPlaces() {
        Path index = Path.of("data/attractions_index.json");
        if (!Files.exists(index)) {
            index = Path.of("..").resolve(index);
        }
        var store = new AttractionStore(new ObjectMapper(), index.toString());
        store.load();
        var core = store.curatedForCity("武汉").orElseThrow();
        assertThat(core).hasSizeGreaterThanOrEqualTo(100).allSatisfy(a -> {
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
