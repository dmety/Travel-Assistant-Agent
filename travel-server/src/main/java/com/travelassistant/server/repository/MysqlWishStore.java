package com.travelassistant.server.repository;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "travel.persistence", havingValue = "mysql")
public class MysqlWishStore implements WishStore {
    private final JdbcTemplate jdbc;

    public MysqlWishStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Place> list(String owner) {
        return jdbc.query(
                "SELECT city,name,tag,description,image FROM travel_wishes WHERE owner=? ORDER BY id DESC",
                (rs, i) ->
                        new Place(
                                rs.getString(1),
                                rs.getString(2),
                                rs.getString(3),
                                rs.getString(4),
                                rs.getString(5)),
                owner);
    }

    @Override
    public void save(String owner, Place place) {
        jdbc.update(
                "INSERT INTO travel_wishes(owner,city,name,tag,description,image) VALUES (?,?,?,?,?,?) "
                        + "ON DUPLICATE KEY UPDATE id=id",
                owner,
                place.city(),
                place.name(),
                place.tag(),
                place.description(),
                place.image());
    }

    @Override
    public void remove(String owner, String city, String name) {
        jdbc.update(
                "DELETE FROM travel_wishes WHERE owner=? AND city=? AND name=?", owner, city, name);
    }
}
