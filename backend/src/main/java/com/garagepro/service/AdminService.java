package com.garagepro.service;

import com.garagepro.dto.ApiDtos.ComplaintResolveRequest;
import com.garagepro.entity.*;
import com.garagepro.repository.*;
import com.garagepro.service.ViewMapper.Audience;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/** Super Admin read models and account controls. Every method re-checks the role (defence in depth). */
@Service
public class AdminService {
    private final UserRepository users;
    private final GarageRepository garages;
    private final MechanicRepository mechanics;
    private final BookingRepository bookings;
    private final ReviewRepository reviews;
    private final PaymentRepository payments;
    private final ComplaintRepository complaints;
    private final CurrentUserService current;
    private final NotificationService notifier;
    private final ViewMapper views;

    public AdminService(UserRepository users, GarageRepository garages, MechanicRepository mechanics,
                        BookingRepository bookings, ReviewRepository reviews, PaymentRepository payments,
                        ComplaintRepository complaints, CurrentUserService current,
                        NotificationService notifier, ViewMapper views) {
        this.users = users;
        this.garages = garages;
        this.mechanics = mechanics;
        this.bookings = bookings;
        this.reviews = reviews;
        this.payments = payments;
        this.complaints = complaints;
        this.current = current;
        this.notifier = notifier;
        this.views = views;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> dashboard() {
        current.require(Role.SUPER_ADMIN);
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("customers", users.countByRole(Role.CUSTOMER));
        map.put("garageOwners", users.countByRole(Role.SHOP_OWNER));
        map.put("garages", garages.count());
        map.put("approvedGarages", garages.countByStatus(GarageStatus.APPROVED));
        map.put("pendingGarages", garages.countByStatus(GarageStatus.PENDING));
        map.put("rejectedGarages", garages.countByStatus(GarageStatus.REJECTED));
        map.put("mechanics", mechanics.count());
        map.put("bookings", bookings.count());
        map.put("completedBookings", bookings.countByStatus(BookingStatus.COMPLETED));
        map.put("requestedBookings", bookings.countByStatus(BookingStatus.REQUESTED));
        map.put("reviews", reviews.count());
        map.put("openComplaints", complaints.findAllByOrderByCreatedAtDesc().stream()
                .filter(c -> c.getStatus() == Complaint.Status.OPEN).count());
        return map;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> users(Role role) {
        current.require(Role.SUPER_ADMIN);
        List<AppUser> list = role == null ? users.findAll() : users.findByRoleOrderByCreatedAtDesc(role);
        List<Map<String, Object>> out = new ArrayList<>();
        for (AppUser u : list) out.add(views.user(u));
        return out;
    }

    @Transactional
    public Map<String, Object> setUserActive(Long id, boolean active) {
        current.require(Role.SUPER_ADMIN);
        AppUser target = users.findById(id).orElseThrow(() -> new NoSuchElementException("User not found"));
        if (target.getRole() == Role.SUPER_ADMIN) {
            throw new IllegalStateException("The Super Admin account cannot be deactivated");
        }
        target.setActive(active);
        users.save(target);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("message", "User status updated");
        res.put("id", target.getId());
        res.put("active", target.isActive());
        return res;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> bookings() {
        current.require(Role.SUPER_ADMIN);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Booking b : bookings.findAllByOrderByCreatedAtDesc()) out.add(views.booking(b, Audience.ADMIN));
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> reviews() {
        current.require(Role.SUPER_ADMIN);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Review r : reviews.findAllByOrderByCreatedAtDesc()) out.add(views.review(r, true, true));
        return out;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> complaints() {
        current.require(Role.SUPER_ADMIN);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Complaint c : complaints.findAllByOrderByCreatedAtDesc()) out.add(views.complaint(c));
        return out;
    }

    @Transactional
    public Map<String, Object> resolveComplaint(Long id, ComplaintResolveRequest req) {
        current.require(Role.SUPER_ADMIN);
        Complaint c = complaints.findById(id).orElseThrow(() -> new NoSuchElementException("Complaint not found"));
        c.setStatus(Complaint.Status.RESOLVED);
        c.setAdminResponse(req.response().trim());
        c.setResolvedAt(LocalDateTime.now());
        complaints.save(c);
        notifier.send(c.getCustomer(), "Complaint resolved", "Your complaint '" + c.getSubject() + "' has a response: " + c.getAdminResponse());
        return views.complaint(c);
    }
}
