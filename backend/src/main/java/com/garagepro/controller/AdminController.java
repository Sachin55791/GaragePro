package com.garagepro.controller;

import com.garagepro.dto.ApiDtos.*;
import com.garagepro.entity.GarageStatus;
import com.garagepro.entity.PlatformSetting;
import com.garagepro.entity.Role;
import com.garagepro.service.AdminService;
import com.garagepro.service.CurrentUserService;
import com.garagepro.service.GarageService;
import com.garagepro.service.SettingsService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    private final AdminService admin;
    private final GarageService garages;
    private final SettingsService settings;
    private final CurrentUserService current;

    public AdminController(AdminService admin, GarageService garages, SettingsService settings, CurrentUserService current) {
        this.admin = admin;
        this.garages = garages;
        this.settings = settings;
        this.current = current;
    }

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard() {
        return admin.dashboard();
    }

    @GetMapping("/garages")
    public List<Map<String, Object>> garages(@RequestParam(required = false) GarageStatus status) {
        return garages.adminList(status);
    }

    @PutMapping("/garages/{id}/decision")
    public Map<String, Object> decision(@PathVariable Long id, @Valid @RequestBody DecisionRequest d) {
        return garages.adminDecision(id, d);
    }

    @GetMapping("/users")
    public List<Map<String, Object>> users(@RequestParam(required = false) Role role) {
        return admin.users(role);
    }

    @PutMapping("/users/{id}/status")
    public Map<String, Object> userStatus(@PathVariable Long id, @RequestBody UserStatusRequest req) {
        return admin.setUserActive(id, req.active());
    }

    @GetMapping("/bookings")
    public List<Map<String, Object>> bookings() {
        return admin.bookings();
    }

    @GetMapping("/reviews")
    public List<Map<String, Object>> reviews() {
        return admin.reviews();
    }

    @GetMapping("/complaints")
    public List<Map<String, Object>> complaints() {
        return admin.complaints();
    }

    @PutMapping("/complaints/{id}/resolve")
    public Map<String, Object> resolve(@PathVariable Long id, @Valid @RequestBody ComplaintResolveRequest req) {
        return admin.resolveComplaint(id, req);
    }

    @GetMapping("/settings")
    public PlatformSetting getSettings() {
        current.require(Role.SUPER_ADMIN);
        return settings.get();
    }

    @PutMapping("/settings")
    public PlatformSetting updateSettings(@RequestBody PlatformSettingRequest req) {
        current.require(Role.SUPER_ADMIN);
        return settings.update(req);
    }
}
