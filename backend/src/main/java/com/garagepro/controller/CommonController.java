package com.garagepro.controller;

import com.garagepro.dto.ApiDtos.ChangePasswordRequest;
import com.garagepro.dto.ApiDtos.ProfileUpdateRequest;
import com.garagepro.entity.AppNotification;
import com.garagepro.entity.AppUser;
import com.garagepro.repository.NotificationRepository;
import com.garagepro.repository.UserRepository;
import com.garagepro.service.*;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.*;

/** Endpoints available to every logged-in role: profile, password, uploads, notifications. */
@RestController
@RequestMapping("/api")
public class CommonController {
    private final CurrentUserService current;
    private final UserRepository users;
    private final NotificationRepository notifications;
    private final SettingsService settings;
    private final AuthService auth;
    private final FileStorageService storage;
    private final ViewMapper views;

    public CommonController(CurrentUserService current, UserRepository users, NotificationRepository notifications,
                            SettingsService settings, AuthService auth, FileStorageService storage, ViewMapper views) {
        this.current = current;
        this.users = users;
        this.notifications = notifications;
        this.settings = settings;
        this.auth = auth;
        this.storage = storage;
        this.views = views;
    }

    @GetMapping("/me")
    public Map<String, Object> me() {
        AppUser u = current.get();
        Map<String, Object> res = new LinkedHashMap<>(views.user(u));
        res.put("mustChangePassword", u.isMustChangePassword());
        res.put("settings", settings.get());
        return res;
    }

    @PutMapping("/me")
    @Transactional
    public Map<String, Object> updateProfile(@Valid @RequestBody ProfileUpdateRequest req) {
        AppUser u = current.get();
        u.setName(req.name().trim());
        u.setPhone(req.phone().trim());
        users.save(u);
        return Map.of("message", "Profile updated", "name", u.getName(), "phone", u.getPhone());
    }

    @PostMapping("/me/password")
    public Map<String, Object> changePassword(@Valid @RequestBody ChangePasswordRequest req) {
        return auth.changePassword(req);
    }

    @PostMapping(value = "/uploads/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String, Object> uploadImage(@RequestParam("file") MultipartFile file,
                                           @RequestParam("category") String category) throws IOException {
        AppUser u = current.get();
        String url = storage.storeImage(file, category, u.getRole());
        return Map.of("url", url, "category", category, "storageMode", storage.storageMode());
    }

    @GetMapping("/notifications")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listNotifications() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (AppNotification n : notifications.findTop100ByRecipientIdOrderByCreatedAtDesc(current.get().getId())) {
            out.add(views.notification(n));
        }
        return out;
    }

    @GetMapping("/notifications/unread-count")
    public Map<String, Object> unreadCount() {
        return Map.of("unread", notifications.countByRecipientIdAndReadFlagFalse(current.get().getId()));
    }

    @PutMapping("/notifications/{id}/read")
    @Transactional
    public Map<String, Object> markRead(@PathVariable Long id) {
        AppUser u = current.get();
        AppNotification n = notifications.findById(id).orElseThrow(() -> new NoSuchElementException("Notification not found"));
        if (!n.getRecipient().getId().equals(u.getId())) {
            throw new NoSuchElementException("Notification not found");
        }
        n.setReadFlag(true);
        notifications.save(n);
        return Map.of("message", "Marked as read", "id", n.getId());
    }

    @PutMapping("/notifications/read-all")
    @Transactional
    public Map<String, Object> markAllRead() {
        int updated = notifications.markAllRead(current.get().getId());
        return Map.of("message", "All notifications marked as read", "updated", updated);
    }
}
