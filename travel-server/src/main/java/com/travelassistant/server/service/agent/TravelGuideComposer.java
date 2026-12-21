package com.travelassistant.server.service.agent;

import com.travelassistant.server.domain.attraction.Attraction;
import com.travelassistant.server.infrastructure.amap.AmapClient;
import java.util.*;
import org.springframework.stereotype.Service;

/** 逐轮重排，直到没有新增的备选景点。每轮只复用查询结果和已撤下的景点。 */
@Service
public class TravelGuideComposer {
    private final AmapClient amap;

    public TravelGuideComposer(AmapClient amap) {
        this.amap = amap;
    }

    public TravelGuide compose(
            PlanningRequest request, List<Attraction> candidates, List<DraftDay> arranged) {
        GuideLookup lookup = new GuideLookup(amap, request, arranged, candidates);
        Map<String, TravelGuide.Slot> alternatives = new LinkedHashMap<>();
        while (true) {
            int before = alternatives.size();
            GuideAssembly assembly =
                    new GuideAssembly(request, candidates, arranged, lookup, alternatives);
            assembly.arrangeDays();
            if (alternatives.size() == before) {
                return assembly.finish();
            }
        }
    }
}
