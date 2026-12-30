package com.travelassistant.server.repository;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "travel.persistence", havingValue = "json", matchIfMissing = true)
public class JsonWishStore implements WishStore {
    private final ObjectMapper mapper;
    private final Path file;
    private volatile Map<String, List<Place>> snapshot;

    public JsonWishStore(ObjectMapper mapper, @Value("${travel.data-directory}") String directory)
            throws IOException {
        this.mapper = mapper;
        file = Files.createDirectories(Path.of(directory)).resolve("wishes.json");
        if (Files.exists(file)) {
            Map<String, List<Place>> loaded =
                    mapper.readValue(file.toFile(), new TypeReference<>() {});
            loaded.replaceAll((owner, places) -> List.copyOf(places));
            snapshot = Map.copyOf(loaded);
        } else {
            snapshot = Map.of();
            PersistenceSupport.writeAtomically(file, mapper, snapshot, "收藏");
        }
    }

    @Override
    public List<Place> list(String owner) {
        return snapshot.getOrDefault(owner, List.of());
    }

    @Override
    public synchronized void save(String owner, Place place) {
        var places = new ArrayList<>(list(owner));
        if (places.stream().anyMatch(p -> matches(p, place.city(), place.name()))) {
            return;
        }
        places.addFirst(place);
        commit(owner, places);
    }

    @Override
    public synchronized void remove(String owner, String city, String name) {
        var places = new ArrayList<>(list(owner));
        if (places.removeIf(p -> matches(p, city, name))) {
            commit(owner, places);
        }
    }

    private static boolean matches(Place place, String city, String name) {
        return place.city().equals(city) && place.name().equals(name);
    }

    private void commit(String owner, List<Place> places) {
        var next = new HashMap<>(snapshot);
        if (places.isEmpty()) {
            next.remove(owner);
        } else {
            next.put(owner, List.copyOf(places));
        }
        PersistenceSupport.writeAtomically(file, mapper, next, "收藏");
        snapshot = next;
    }
}
