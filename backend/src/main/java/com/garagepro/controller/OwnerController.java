package com.garagepro.controller;

import com.garagepro.dto.ApiDtos.*;
import com.garagepro.service.BookingService;
import com.garagepro.service.GarageService;
import com.garagepro.service.OwnerReportService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/owner")
public class OwnerController {
    private final GarageService garages;
    private final BookingService bookings;
    private final OwnerReportService reports;

    public OwnerController(GarageService garages, BookingService bookings, OwnerReportService reports) {
        this.garages = garages;
        this.bookings = bookings;
        this.reports = reports;
    }

    @GetMapping("/garage")
    public Map<String, Object> garage() {
        return garages.ownerGarageView();
    }

    @PutMapping("/garage")
    public Map<String, Object> updateGarage(@Valid @RequestBody GarageProfileUpdateRequest req) {
        return garages.updateOwnerGarage(req);
    }

    @GetMapping("/bookings")
    public List<Map<String, Object>> bookings() {
        return bookings.ownerBookings();
    }

    @PutMapping("/bookings/{id}/decision")
    public Map<String, Object> decision(@PathVariable Long id, @Valid @RequestBody DecisionRequest d) {
        return bookings.ownerDecision(id, d);
    }

    @PostMapping("/bookings/{id}/assign-mechanic")
    public Map<String, Object> assign(@PathVariable Long id, @Valid @RequestBody AssignMechanicRequest req) {
        return bookings.assignMechanic(id, req.mechanicId());
    }

    @PutMapping("/bookings/{id}/status")
    public Map<String, Object> status(@PathVariable Long id, @Valid @RequestBody StatusUpdateRequest req) {
        return bookings.ownerUpdateStatus(id, req);
    }

    @PutMapping("/bookings/{id}/price")
    public Map<String, Object> price(@PathVariable Long id, @RequestBody Map<String, Double> body) {
        Double price = body == null ? null : body.get("finalPrice");
        if (price == null) throw new IllegalArgumentException("finalPrice is required");
        return bookings.ownerSetPrice(id, price);
    }

    @GetMapping("/mechanics")
    public List<Map<String, Object>> mechanics() {
        return garages.listMechanics();
    }

    @PostMapping("/mechanics")
    public Map<String, Object> addMechanic(@Valid @RequestBody MechanicRequest req) {
        return garages.addMechanic(req);
    }

    @PutMapping("/mechanics/{id}")
    public Map<String, Object> updateMechanic(@PathVariable Long id, @Valid @RequestBody MechanicRequest req) {
        return garages.updateMechanic(id, req);
    }

    @DeleteMapping("/mechanics/{id}")
    public Map<String, Object> removeMechanic(@PathVariable Long id) {
        return garages.removeMechanic(id);
    }

    @PutMapping("/mechanics/{id}/location")
    public Map<String, Object> mechanicLocation(@PathVariable Long id,
                                                @RequestParam(required = false) Long bookingId,
                                                @Valid @RequestBody LocationRequest req) {
        return bookings.ownerUpdateMechanicLocation(id, bookingId, req);
    }

    @GetMapping("/earnings")
    public Map<String, Object> earnings() {
        return reports.earnings();
    }

    @GetMapping("/reviews")
    public List<Map<String, Object>> reviews() {
        return reports.reviews();
    }
}
