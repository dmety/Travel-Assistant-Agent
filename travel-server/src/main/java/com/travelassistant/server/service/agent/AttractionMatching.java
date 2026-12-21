package com.travelassistant.server.service.agent;

import static com.travelassistant.server.service.place.PlaceResolver.normalizeRegion;

import com.travelassistant.server.domain.attraction.Attraction;

/** 候选筛选、按日排程和最终核对共用同一套必去点匹配规则。 */
final class AttractionMatching {
    private AttractionMatching() {}

    static boolean matchesMustVisit(String requestedName, Attraction attraction) {
        if (requestedName == null
                || requestedName.isBlank()
                || attraction == null
                || attraction.name() == null
                || attraction.name().isBlank()) {
            return false;
        }
        String requested = normalizePlaceName(requestedName);
        String actual = normalizePlaceName(attraction.name());
        return actual.equals(requested) || actual.contains(requested);
    }

    static boolean belongsToDestination(String destination, Attraction attraction) {
        return sameRegion(destination, attraction.city())
                || sameRegion(destination, attraction.province());
    }

    static boolean sameRegion(String left, String right) {
        return left != null
                && right != null
                && normalizeRegion(left).equals(normalizeRegion(right));
    }

    static String normalizePlaceName(String value) {
        return value.strip().toLowerCase(java.util.Locale.ROOT).replaceAll("[\\s　]+", "");
    }

    static String attractionKey(Attraction attraction) {
        if (attraction.id() != null && !attraction.id().isBlank()) {
            return "id:" + attraction.id();
        }
        return "name:"
                + normalizePlaceName(attraction.name())
                + "|city:"
                + normalizeRegion(attraction.city());
    }
}
