package com.garagepro.controller;

import com.garagepro.dto.ApiDtos.*;
import com.garagepro.service.BookingService;
import com.garagepro.service.CustomerService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/customer")
public class CustomerController {
    private final CustomerService customers;
    private final BookingService bookings;

    public CustomerController(CustomerService customers, BookingService bookings) {
        this.customers = customers;
        this.bookings = bookings;
    }

    @GetMapping("/vehicles")
    public List<Map<String, Object>> vehicles() {
        return customers.vehicles();
    }

    @PostMapping("/vehicles")
    public Map<String, Object> addVehicle(@Valid @RequestBody VehicleRequest req) {
        return customers.addVehicle(req);
    }

    @DeleteMapping("/vehicles/{id}")
    public Map<String, Object> deleteVehicle(@PathVariable Long id) {
        return customers.deleteVehicle(id);
    }

    @PostMapping("/bookings")
    public Map<String, Object> create(@Valid @RequestBody BookingCreateRequest req) {
        return bookings.create(req);
    }

    @GetMapping("/bookings")
    public List<Map<String, Object>> list() {
        return bookings.customerBookings();
    }

    @GetMapping("/bookings/{id}/tracking")
    public Map<String, Object> tracking(@PathVariable Long id) {
        return bookings.customerTracking(id);
    }

    @PostMapping("/bookings/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable Long id, @RequestBody(required = false) Map<String, String> body) {
        return bookings.cancel(id, body == null ? null : body.get("reason"));
    }

    @PostMapping("/bookings/{id}/review")
    public Map<String, Object> review(@PathVariable Long id, @Valid @RequestBody ReviewRequest req) {
        return bookings.review(id, req);
    }

    @GetMapping("/complaints")
    public List<Map<String, Object>> complaints() {
        return customers.myComplaints();
    }

    @PostMapping("/complaints")
    public Map<String, Object> fileComplaint(@Valid @RequestBody ComplaintRequest req) {
        return customers.fileComplaint(req);
    }
}
