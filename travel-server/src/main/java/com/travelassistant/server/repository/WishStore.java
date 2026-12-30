package com.travelassistant.server.repository;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

public interface WishStore {
    record Place(
            @NotBlank @Size(max = 100) String city,
            @NotBlank @Size(max = 255) String name,
            @Size(max = 120) String tag,
            @Size(max = 12000) String description,
            @Size(max = 512) String image) {}

    List<Place> list(String owner);

    void save(String owner, Place place);

    void remove(String owner, String city, String name);
}
