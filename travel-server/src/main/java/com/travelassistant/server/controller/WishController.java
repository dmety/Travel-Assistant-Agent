package com.travelassistant.server.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.security.Principal;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/wishes")
@ConditionalOnProperty(name = "travel.persistence", havingValue = "mysql")
public class WishController {
    private final JdbcTemplate jdbc;

    public WishController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Place(
            @NotBlank @Size(max = 100) String city,
            @NotBlank @Size(max = 255) String name,
            @Size(max = 120) String tag,
            @Size(max = 12000) String description,
            @Size(max = 512) String image) {}

    @GetMapping
    public List<Place> list(Principal user) {
        return jdbc.query(
                "SELECT city,name,tag,description,image FROM travel_wishes WHERE owner=? ORDER BY id DESC",
                (rs, i) ->
                        new Place(
                                rs.getString(1),
                                rs.getString(2),
                                rs.getString(3),
                                rs.getString(4),
                                rs.getString(5)),
                user.getName());
    }

    @PutMapping
    public void save(Principal user, @Valid @RequestBody Place place) {
        jdbc.update(
                "INSERT INTO travel_wishes(owner,city,name,tag,description,image) VALUES (?,?,?,?,?,?) "
                        + "ON DUPLICATE KEY UPDATE id=id",
                user.getName(),
                place.city(),
                place.name(),
                place.tag(),
                place.description(),
                place.image());
    }

    @DeleteMapping
    public void remove(Principal user, @RequestParam String city, @RequestParam String name) {
        jdbc.update(
                "DELETE FROM travel_wishes WHERE owner=? AND city=? AND name=?",
                user.getName(),
                city,
                name);
    }
}
