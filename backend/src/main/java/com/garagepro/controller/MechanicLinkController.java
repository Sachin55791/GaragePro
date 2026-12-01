package com.garagepro.controller;

import com.garagepro.dto.ApiDtos.LocationRequest;
import com.garagepro.entity.BookingStatus;
import com.garagepro.service.MechanicLinkService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Token-authenticated endpoints for the assigned mechanic (no account; the secret link is the credential). */
@RestController
@RequestMapping("/api/mechanic-link/{token}")
public class MechanicLinkController {
    private final MechanicLinkService links;

    public MechanicLinkController(MechanicLinkService links) {
        this.links = links;
    }

    @GetMapping
    public Map<String, Object> view(@PathVariable String token) {
        return links.view(token);
    }

    @PostMapping("/status")
    public Map<String, Object> status(@PathVariable String token, @RequestBody Map<String, String> body) {
        String raw = body == null ? null : body.get("status");
        if (raw == null) throw new IllegalArgumentException("status is required");
        BookingStatus target;
        try {
            target = BookingStatus.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unknown status");
        }
        return links.updateStatus(token, target, body.get("note"));
    }

    @PostMapping("/location")
    public Map<String, Object> location(@PathVariable String token, @Valid @RequestBody LocationRequest req) {
        return links.updateLocation(token, req);
    }
}
