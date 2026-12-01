package com.garagepro.controller;

import com.garagepro.service.GarageService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Garage discovery for any logged-in user. Only APPROVED garages are ever returned. */
@RestController
@RequestMapping("/api/garages")
public class GarageController {
    private final GarageService garages;

    public GarageController(GarageService garages) {
        this.garages = garages;
    }

    @GetMapping("/nearby")
    public List<Map<String, Object>> nearby(@RequestParam double lat, @RequestParam double lng,
                                            @RequestParam(required = false) Double radiusKm) {
        return garages.nearby(lat, lng, radiusKm);
    }

    @GetMapping("/{id}")
    public Map<String, Object> details(@PathVariable Long id) {
        return garages.details(id);
    }
}
