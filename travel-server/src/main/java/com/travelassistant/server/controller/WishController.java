package com.travelassistant.server.controller;

import com.travelassistant.server.repository.WishStore;
import com.travelassistant.server.repository.WishStore.Place;
import jakarta.validation.Valid;
import java.security.Principal;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/wishes")
public class WishController {
    private final WishStore wishes;

    public WishController(WishStore wishes) {
        this.wishes = wishes;
    }

    @GetMapping
    public List<Place> list(Principal user) {
        return wishes.list(user.getName());
    }

    @PutMapping
    public void save(Principal user, @Valid @RequestBody Place place) {
        wishes.save(user.getName(), place);
    }

    @DeleteMapping
    public void remove(Principal user, @RequestParam String city, @RequestParam String name) {
        wishes.remove(user.getName(), city, name);
    }
}
