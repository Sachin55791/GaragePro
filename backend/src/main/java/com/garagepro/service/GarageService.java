package com.garagepro.service;

import com.garagepro.domain.GeoUtils;
import com.garagepro.dto.ApiDtos.*;
import com.garagepro.entity.*;
import com.garagepro.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/** Garage discovery, owner garage/mechanic management and the Super Admin approval workflow. */
@Service
public class GarageService {
    private final GarageRepository garages;
    private final MechanicRepository mechanics;
    private final BookingRepository bookings;
    private final ReviewRepository reviews;
    private final CurrentUserService current;
    private final NotificationService notifier;
    private final SettingsService settings;
    private final FileStorageService storage;
    private final ViewMapper views;

    public GarageService(GarageRepository garages, MechanicRepository mechanics, BookingRepository bookings,
                         ReviewRepository reviews, CurrentUserService current, NotificationService notifier,
                         SettingsService settings, FileStorageService storage, ViewMapper views) {
        this.garages = garages;
        this.mechanics = mechanics;
        this.bookings = bookings;
        this.reviews = reviews;
        this.current = current;
        this.notifier = notifier;
        this.settings = settings;
        this.storage = storage;
        this.views = views;
    }

    // ---------------------------------------------------------------- discovery (any logged-in user)

    @Transactional(readOnly = true)
    public List<Map<String, Object>> nearby(double lat, double lng, Double radiusKm) {
        if (!GeoUtils.validLatitude(lat) || !GeoUtils.validLongitude(lng)) {
            throw new IllegalArgumentException("Latitude/longitude are out of range");
        }
        double maxRadius = radiusKm != null && radiusKm > 0 ? Math.min(radiusKm, 500.0) : settings.get().getDefaultSearchRadiusKm();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Garage g : garages.findByStatus(GarageStatus.APPROVED)) {
            if (g.getOwner() == null || !g.getOwner().isActive()) continue;
            if (g.getLatitude() == null || g.getLongitude() == null) continue;
            double dist = GeoUtils.distanceKm(lat, lng, g.getLatitude(), g.getLongitude());
            if (dist > maxRadius) continue;
            Map<String, Object> item = views.garagePublic(g);
            item.put("distanceKm", Math.round(dist * 10.0) / 10.0);
            result.add(item);
        }
        result.sort(Comparator.comparingDouble(m -> (double) m.get("distanceKm")));
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> details(Long id) {
        Garage g = garages.findById(id).orElseThrow(() -> new NoSuchElementException("Garage not found"));
        if (g.getStatus() != GarageStatus.APPROVED || !g.getOwner().isActive()) {
            throw new NoSuchElementException("Garage not found");
        }
        List<Map<String, Object>> reviewViews = new ArrayList<>();
        for (Review r : reviews.findByGarageIdOrderByCreatedAtDesc(g.getId())) {
            reviewViews.add(views.review(r, false, false));
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("garage", views.garagePublic(g));
        res.put("averageRating", views.garagePublic(g).get("averageRating"));
        res.put("reviews", reviewViews);
        return res;
    }

    // ---------------------------------------------------------------- owner: own garage

    public Garage ownerGarage() {
        current.require(Role.SHOP_OWNER);
        AppUser owner = current.get();
        return garages.findFirstByOwnerId(owner.getId())
                .orElseThrow(() -> new NoSuchElementException("Garage profile not found for this owner"));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> ownerGarageView() {
        return views.garagePrivate(ownerGarage(), false);
    }

    @Transactional
    public Map<String, Object> updateOwnerGarage(GarageProfileUpdateRequest req) {
        Garage g = ownerGarage();
        g.setName(req.name().trim());
        g.setDescription(blankToNull(req.description()));
        g.setAddress(req.address().trim());
        g.setCity(blankToNull(req.city()));
        g.setState(blankToNull(req.state()));
        if (req.phone() != null && !req.phone().isBlank()) g.setPhone(req.phone().trim());
        if (req.latitude() != null) g.setLatitude(req.latitude());
        if (req.longitude() != null) g.setLongitude(req.longitude());
        g.setWorkingHours(blankToNull(req.workingHours()));
        g.setServices(blankToNull(req.services()));
        if (req.imageUrl() != null) g.setImageUrl(storage.requireTrustedUrl(req.imageUrl()));
        if (req.workshopImages() != null) {
            StringJoiner joiner = new StringJoiner(",");
            for (String url : req.workshopImages().split(",")) {
                String trimmed = url.trim();
                if (!trimmed.isEmpty()) joiner.add(storage.requireTrustedUrl(trimmed));
            }
            g.setWorkshopImages(joiner.length() == 0 ? null : joiner.toString());
        }
        if (req.documentUrl() != null) g.setDocumentUrl(storage.requireTrustedUrl(req.documentUrl()));
        garages.save(g);
        return views.garagePrivate(g, false);
    }

    // ---------------------------------------------------------------- owner: mechanics

    @Transactional(readOnly = true)
    public List<Map<String, Object>> listMechanics() {
        Garage g = ownerGarage();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Mechanic m : mechanics.findByGarageId(g.getId())) {
            Map<String, Object> view = views.mechanic(m, true);
            view.put("busy", bookings.existsByMechanicIdAndStatusIn(m.getId(), com.garagepro.domain.BookingStateMachine.MECHANIC_BUSY));
            out.add(view);
        }
        return out;
    }

    @Transactional
    public Map<String, Object> addMechanic(MechanicRequest req) {
        Garage g = ownerGarage();
        Mechanic m = new Mechanic();
        m.setGarage(g);
        applyMechanic(m, req);
        m.setActive(req.active() == null || req.active());
        if (g.getLatitude() != null && g.getLongitude() != null) {
            m.setCurrentLatitude(g.getLatitude());
            m.setCurrentLongitude(g.getLongitude());
            m.setLastLocationUpdatedAt(LocalDateTime.now());
        }
        return views.mechanic(mechanics.save(m), true);
    }

    @Transactional
    public Map<String, Object> updateMechanic(Long mechanicId, MechanicRequest req) {
        Garage g = ownerGarage();
        Mechanic m = mechanics.findByIdAndGarageId(mechanicId, g.getId())
                .orElseThrow(() -> new NoSuchElementException("Mechanic not found in your garage"));
        applyMechanic(m, req);
        if (req.active() != null) {
            if (!req.active() && bookings.existsByMechanicIdAndStatusIn(m.getId(), com.garagepro.domain.BookingStateMachine.MECHANIC_BUSY)) {
                throw new IllegalStateException("This mechanic is on an active job and cannot be deactivated yet");
            }
            m.setActive(req.active());
        }
        return views.mechanic(mechanics.save(m), true);
    }

    @Transactional
    public Map<String, Object> removeMechanic(Long mechanicId) {
        Garage g = ownerGarage();
        Mechanic m = mechanics.findByIdAndGarageId(mechanicId, g.getId())
                .orElseThrow(() -> new NoSuchElementException("Mechanic not found in your garage"));
        if (bookings.existsByMechanicIdAndStatusIn(m.getId(), com.garagepro.domain.BookingStateMachine.MECHANIC_BUSY)) {
            throw new IllegalStateException("This mechanic is on an active job and cannot be removed yet");
        }
        Map<String, Object> res = new LinkedHashMap<>();
        if (bookings.existsByMechanicId(m.getId())) {
            m.setActive(false); // keep history intact for past bookings
            mechanics.save(m);
            res.put("message", "Mechanic has past jobs, so the profile was deactivated instead of deleted");
            res.put("deleted", false);
        } else {
            mechanics.delete(m);
            res.put("message", "Mechanic removed");
            res.put("deleted", true);
        }
        res.put("id", mechanicId);
        return res;
    }

    private void applyMechanic(Mechanic m, MechanicRequest req) {
        m.setName(req.name().trim());
        m.setPhone(blankToNull(req.phone()));
        m.setSkills(blankToNull(req.skills()));
        if (req.photoUrl() != null) m.setPhotoUrl(storage.requireTrustedUrl(req.photoUrl()));
    }

    // ---------------------------------------------------------------- Super Admin: approvals

    @Transactional(readOnly = true)
    public List<Map<String, Object>> adminList(GarageStatus status) {
        current.require(Role.SUPER_ADMIN);
        List<Garage> list = status == null ? garages.findAllByOrderByCreatedAtDesc() : garages.findByStatus(status);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Garage g : list) out.add(views.garagePrivate(g, true));
        return out;
    }

    @Transactional
    public Map<String, Object> adminDecision(Long id, DecisionRequest d) {
        current.require(Role.SUPER_ADMIN);
        Garage g = garages.findById(id).orElseThrow(() -> new NoSuchElementException("Garage not found"));
        boolean approved = d.isApprovedDecision();
        g.setStatus(approved ? GarageStatus.APPROVED : GarageStatus.REJECTED);
        g.setAdminNote(d.reason() == null || d.reason().isBlank()
                ? (approved ? "Approved by Super Admin" : "Rejected by Super Admin")
                : d.reason().trim());
        garages.save(g);
        notifier.send(g.getOwner(),
                approved ? "Garage approved" : "Garage application rejected",
                approved
                        ? "Your garage '" + g.getName() + "' is now APPROVED and visible in customer searches."
                        : "Your garage '" + g.getName() + "' was REJECTED. Reason: " + g.getAdminNote());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("message", "Garage decision saved");
        res.put("status", g.getStatus().name());
        return res;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
