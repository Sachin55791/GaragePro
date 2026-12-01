package com.garagepro.service;

import com.garagepro.domain.BookingStateMachine;
import com.garagepro.domain.GeoUtils;
import com.garagepro.dto.ApiDtos.*;
import com.garagepro.entity.*;
import com.garagepro.repository.*;
import com.garagepro.service.ViewMapper.Audience;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.*;

/** All booking lifecycle rules live here (controllers only translate HTTP to these calls). */
@Service
public class BookingService {
    private static final int MAX_ACTIVE_REQUESTS_PER_CUSTOMER = 5;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final BookingRepository bookings;
    private final GarageRepository garages;
    private final MechanicRepository mechanics;
    private final VehicleRepository vehicles;
    private final ReviewRepository reviews;
    private final PaymentRepository payments;
    private final CurrentUserService current;
    private final GarageService garageService;
    private final NotificationService notifier;
    private final SettingsService settings;
    private final FileStorageService storage;
    private final ViewMapper views;

    public BookingService(BookingRepository bookings, GarageRepository garages, MechanicRepository mechanics,
                          VehicleRepository vehicles, ReviewRepository reviews, PaymentRepository payments,
                          CurrentUserService current, GarageService garageService, NotificationService notifier,
                          SettingsService settings, FileStorageService storage, ViewMapper views) {
        this.bookings = bookings;
        this.garages = garages;
        this.mechanics = mechanics;
        this.vehicles = vehicles;
        this.reviews = reviews;
        this.payments = payments;
        this.current = current;
        this.garageService = garageService;
        this.notifier = notifier;
        this.settings = settings;
        this.storage = storage;
        this.views = views;
    }

    // ================================================================ customer

    @Transactional
    public Map<String, Object> create(BookingCreateRequest req) {
        current.require(Role.CUSTOMER);
        AppUser customer = current.get();
        Garage g = garages.findById(req.garageId()).orElseThrow(() -> new NoSuchElementException("Garage not found"));
        if (g.getStatus() != GarageStatus.APPROVED || !g.getOwner().isActive()) {
            throw new IllegalStateException("Selected garage is not available");
        }
        if (req.serviceType() == ServiceType.ROADSIDE_ASSISTANCE
                && (!GeoUtils.validLatitude(req.latitude()) || !GeoUtils.validLongitude(req.longitude()))) {
            throw new IllegalArgumentException("Breakdown location (latitude and longitude) is required for roadside assistance");
        }
        long active = bookings.countByCustomerIdAndStatusIn(customer.getId(), EnumSet.of(
                BookingStatus.REQUESTED, BookingStatus.ACCEPTED, BookingStatus.MECHANIC_ASSIGNED,
                BookingStatus.ON_THE_WAY, BookingStatus.ARRIVED, BookingStatus.IN_PROGRESS));
        if (active >= MAX_ACTIVE_REQUESTS_PER_CUSTOMER) {
            throw new IllegalStateException("You already have " + MAX_ACTIVE_REQUESTS_PER_CUSTOMER + " active requests. Complete or cancel one first.");
        }

        Booking b = new Booking();
        b.setCustomer(customer);
        b.setGarage(g);
        b.setServiceType(req.serviceType());
        b.setRequestedService(blankToNull(req.requestedService()));
        b.setProblemDescription(req.problemDescription().trim());
        b.setCustomerAddress(req.customerAddress().trim());
        b.setLatitude(req.latitude());
        b.setLongitude(req.longitude());
        b.setPhotoUrl(storage.requireTrustedUrl(req.photoUrl()));
        b.setStatus(BookingStatus.REQUESTED);
        b.setEstimatedPrice(settings.get().getDefaultServiceFeeInr());

        if (req.vehicleId() != null) {
            b.setVehicle(vehicles.findByIdAndCustomerId(req.vehicleId(), customer.getId())
                    .orElseThrow(() -> new NoSuchElementException("Vehicle not found")));
        } else if (notBlank(req.vehicleMake()) || notBlank(req.vehicleModel()) || notBlank(req.registrationNumber())) {
            Vehicle v = new Vehicle();
            v.setCustomer(customer);
            v.setVehicleType(blankToNull(req.vehicleType()));
            v.setMake(req.vehicleMake() == null ? "" : req.vehicleMake().trim());
            v.setModel(req.vehicleModel() == null ? "" : req.vehicleModel().trim());
            v.setRegistrationNumber(blankToNull(req.registrationNumber()));
            v.setFuelType(blankToNull(req.fuelType()));
            b.setVehicle(vehicles.save(v));
        }

        Booking saved = bookings.save(b);
        notifier.send(g.getOwner(), "New service request #" + saved.getId(),
                customer.getName() + " requested " + prettyService(saved) + " at " + saved.getCustomerAddress());
        return views.booking(saved, Audience.CUSTOMER);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> customerBookings() {
        current.require(Role.CUSTOMER);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Booking b : bookings.findByCustomerIdOrderByCreatedAtDesc(current.get().getId())) {
            out.add(views.booking(b, Audience.CUSTOMER));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> customerTracking(Long id) {
        current.require(Role.CUSTOMER);
        Booking b = bookings.findByIdAndCustomerId(id, current.get().getId())
                .orElseThrow(() -> new NoSuchElementException("Booking not found"));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("bookingId", b.getId());
        res.put("status", b.getStatus().name());
        res.put("estimatedArrival", b.getEstimatedArrival());
        res.put("liveTrackingEnabled", b.isLiveTrackingEnabled());
        res.put("customerLatitude", b.getLatitude());
        res.put("customerLongitude", b.getLongitude());
        if (b.getMechanic() != null) {
            res.put("mechanicName", b.getMechanic().getName());
            res.put("mechanicPhone", b.getMechanic().getPhone());
        }
        if (b.isLiveTrackingEnabled()) {
            res.put("mechanicLatitude", b.getMechanicLatitude());
            res.put("mechanicLongitude", b.getMechanicLongitude());
            res.put("mechanicLocationUpdatedAt", b.getMechanicLocationUpdatedAt());
        }
        return res;
    }

    @Transactional
    public Map<String, Object> cancel(Long id, String reason) {
        current.require(Role.CUSTOMER);
        Booking b = bookings.findByIdForUpdate(id).orElseThrow(() -> new NoSuchElementException("Booking not found"));
        if (!b.getCustomer().getId().equals(current.get().getId())) {
            throw new NoSuchElementException("Booking not found");
        }
        if (!BookingStateMachine.customerMayCancel(b.getStatus())) {
            throw new IllegalStateException("Booking cannot be cancelled once status is " + b.getStatus());
        }
        String note = reason == null || reason.isBlank() ? "Cancelled by customer" : trim(reason, 300);
        transition(b, BookingStatus.CANCELLED, note, null, true);
        return Map.of("message", "Booking cancelled", "status", BookingStatus.CANCELLED.name());
    }

    @Transactional
    public Map<String, Object> review(Long id, ReviewRequest req) {
        current.require(Role.CUSTOMER);
        AppUser customer = current.get();
        Booking b = bookings.findByIdAndCustomerId(id, customer.getId())
                .orElseThrow(() -> new NoSuchElementException("Booking not found"));
        if (b.getStatus() != BookingStatus.COMPLETED) {
            throw new IllegalStateException("Reviews can only be submitted after the service is COMPLETED");
        }
        if (reviews.existsByBookingId(b.getId())) {
            throw new IllegalStateException("A review has already been submitted for this booking");
        }
        Review r = new Review();
        r.setBooking(b);
        r.setCustomer(customer);
        r.setGarage(b.getGarage());
        r.setRating(req.rating());
        r.setComment(req.comment() == null ? "" : req.comment().trim());
        Review saved = reviews.save(r);
        notifier.send(b.getGarage().getOwner(), "New review received",
                customer.getName() + " rated booking #" + b.getId() + " " + req.rating() + "/5");
        return views.review(saved, true, true);
    }

    // ================================================================ garage owner

    @Transactional(readOnly = true)
    public List<Map<String, Object>> ownerBookings() {
        Garage g = garageService.ownerGarage();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Booking b : bookings.findByGarageIdOrderByCreatedAtDesc(g.getId())) {
            out.add(views.booking(b, Audience.OWNER));
        }
        return out;
    }

    @Transactional
    public Map<String, Object> ownerDecision(Long id, DecisionRequest d) {
        Garage g = garageService.ownerGarage();
        Booking b = lockOwned(id, g);
        if (b.getStatus() != BookingStatus.REQUESTED) {
            throw new IllegalStateException("Only REQUESTED bookings can be accepted or rejected");
        }
        BookingStatus target = d.isApprovedDecision() ? BookingStatus.ACCEPTED : BookingStatus.REJECTED;
        transition(b, target, d.reason(), null, false);
        return Map.of("message", "Booking decision saved", "status", target.name());
    }

    @Transactional
    public Map<String, Object> assignMechanic(Long id, Long mechanicId) {
        Garage g = garageService.ownerGarage();
        Booking b = lockOwned(id, g);
        if (b.getStatus() != BookingStatus.ACCEPTED) {
            throw new IllegalStateException("A mechanic can only be assigned while the booking is ACCEPTED");
        }
        if (b.getMechanic() != null) {
            throw new IllegalStateException("A mechanic is already assigned to booking #" + b.getId());
        }
        Mechanic m = mechanics.findByIdAndGarageIdForUpdate(mechanicId, g.getId())
                .orElseThrow(() -> new NoSuchElementException("Mechanic not found in your garage"));
        if (!m.isActive()) {
            throw new IllegalStateException("Selected mechanic is inactive");
        }
        if (bookings.existsByMechanicIdAndStatusIn(m.getId(), BookingStateMachine.MECHANIC_BUSY)) {
            throw new IllegalStateException(m.getName() + " is already assigned to another active job");
        }
        b.setMechanic(m);
        b.setMechanicAccessToken(newToken());
        if (m.getCurrentLatitude() != null && m.getCurrentLongitude() != null) {
            b.setMechanicLatitude(m.getCurrentLatitude());
            b.setMechanicLongitude(m.getCurrentLongitude());
            b.setMechanicLocationUpdatedAt(LocalDateTime.now());
        }
        transition(b, BookingStatus.MECHANIC_ASSIGNED, null, null, false);
        notifier.send(b.getCustomer(), "Mechanic assigned",
                m.getName() + (m.getPhone() == null ? "" : " (" + m.getPhone() + ")") + " will handle request #" + b.getId());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("message", "Mechanic assigned");
        res.put("mechanicName", m.getName());
        res.put("mechanicLinkToken", b.getMechanicAccessToken());
        return res;
    }

    @Transactional
    public Map<String, Object> ownerUpdateStatus(Long id, StatusUpdateRequest req) {
        Garage g = garageService.ownerGarage();
        Booking b = lockOwned(id, g);
        if (!BookingStateMachine.PROGRESS_TARGETS.contains(req.status())) {
            throw new IllegalArgumentException("Use the accept/reject, assign-mechanic or cancel actions for " + req.status());
        }
        if (b.getMechanic() == null) {
            throw new IllegalStateException("Assign a mechanic before updating service progress");
        }
        if (req.finalPrice() != null) {
            applyFinalPrice(b, req.finalPrice());
        }
        transition(b, req.status(), req.ownerNote(), req.estimatedArrival(), false);
        return Map.of("message", "Booking status updated", "status", b.getStatus().name());
    }

    @Transactional
    public Map<String, Object> ownerSetPrice(Long id, double price) {
        Garage g = garageService.ownerGarage();
        Booking b = lockOwned(id, g);
        if (b.getStatus() != BookingStatus.IN_PROGRESS && b.getStatus() != BookingStatus.COMPLETED) {
            throw new IllegalStateException("The final price can be set once work is IN_PROGRESS or COMPLETED");
        }
        applyFinalPrice(b, price);
        bookings.save(b);
        notifier.send(b.getCustomer(), "Final amount updated",
                "Request #" + b.getId() + ": amount due is now INR " + price);
        return Map.of("message", "Final price saved", "finalPrice", price);
    }

    @Transactional
    public Map<String, Object> ownerUpdateMechanicLocation(Long mechanicId, Long bookingId, LocationRequest req) {
        Garage g = garageService.ownerGarage();
        Mechanic m = mechanics.findByIdAndGarageId(mechanicId, g.getId())
                .orElseThrow(() -> new NoSuchElementException("Mechanic not found in your garage"));
        Booking b = null;
        if (bookingId != null) {
            b = lockOwned(bookingId, g);
            if (b.getMechanic() == null || !b.getMechanic().getId().equals(m.getId())) {
                throw new IllegalStateException("This mechanic is not assigned to booking #" + bookingId);
            }
        }
        recordLocation(m, b, req.latitude(), req.longitude());
        return Map.of("message", "Location updated");
    }

    // ================================================================ shared building blocks

    /** Loads a booking under a row lock and verifies it belongs to the given garage. */
    Booking lockOwned(Long bookingId, Garage garage) {
        Booking b = bookings.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new NoSuchElementException("Booking not found for this garage"));
        if (!b.getGarage().getId().equals(garage.getId())) {
            throw new NoSuchElementException("Booking not found for this garage");
        }
        return b;
    }

    /**
     * The single place where a booking changes status: validates the transition, applies side effects,
     * and notifies customer and garage owner in real time.
     */
    void transition(Booking b, BookingStatus target, String note, String eta, boolean notifyOwnerOnly) {
        BookingStatus from = b.getStatus();
        if (!BookingStateMachine.canTransition(from, target)) {
            throw new IllegalStateException("Invalid booking status transition from " + from + " to " + target);
        }
        if (target == BookingStatus.ON_THE_WAY && settings.get().isLiveTrackingEnabled()) {
            b.setLiveTrackingEnabled(true);
        }
        if (BookingStateMachine.isTerminal(target) || target == BookingStatus.IN_PROGRESS) {
            b.setLiveTrackingEnabled(false);
        }
        if (note != null && !note.isBlank()) b.setOwnerNote(trim(note, 500));
        if (eta != null && !eta.isBlank()) b.setEstimatedArrival(trim(eta, 100));
        b.setStatus(target);
        bookings.save(b);

        String title = switch (target) {
            case ACCEPTED -> "Request accepted";
            case REJECTED -> "Request rejected";
            case CANCELLED -> "Request cancelled";
            case MECHANIC_ASSIGNED -> "Mechanic assigned";
            case ON_THE_WAY -> "Mechanic is on the way";
            case ARRIVED -> "Mechanic has arrived";
            case IN_PROGRESS -> "Service in progress";
            case COMPLETED -> "Service completed";
            default -> "Request updated";
        };
        String text = "Request #" + b.getId() + " is now " + target.name().replace('_', ' ')
                + (b.getOwnerNote() != null && (target == BookingStatus.REJECTED || target == BookingStatus.CANCELLED)
                ? " - " + b.getOwnerNote() : "");
        if (target == BookingStatus.COMPLETED) {
            text += ". You can now pay and leave a review.";
        }
        if (!notifyOwnerOnly && target != BookingStatus.MECHANIC_ASSIGNED) {
            notifier.send(b.getCustomer(), title, text);
        }
        if (notifyOwnerOnly || target == BookingStatus.CANCELLED) {
            notifier.send(b.getGarage().getOwner(), title, text);
        }
        // let the customer's open tracking screen refresh instantly
        notifier.push(b.getCustomer(), "/queue/booking", Map.of("bookingId", b.getId(), "status", target.name()));
    }

    /** Persists a mechanic position and pushes it live to the customer when tracking is active for the job. */
    void recordLocation(Mechanic m, Booking b, double lat, double lng) {
        if (b != null && !BookingStateMachine.isMechanicBusy(b.getStatus())) {
            throw new IllegalStateException("Location sharing is only available while the job is active");
        }
        LocalDateTime now = LocalDateTime.now();
        m.setCurrentLatitude(lat);
        m.setCurrentLongitude(lng);
        m.setLastLocationUpdatedAt(now);
        m.setLiveTrackingEnabled(b != null);
        mechanics.save(m);
        if (b == null) return;
        b.setMechanicLatitude(lat);
        b.setMechanicLongitude(lng);
        b.setMechanicLocationUpdatedAt(now);
        if (settings.get().isLiveTrackingEnabled() && b.getStatus() != BookingStatus.IN_PROGRESS) {
            b.setLiveTrackingEnabled(true);
        }
        bookings.save(b);
        if (b.isLiveTrackingEnabled()) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("bookingId", b.getId());
            payload.put("status", b.getStatus().name());
            payload.put("latitude", lat);
            payload.put("longitude", lng);
            payload.put("updatedAt", now.toString());
            notifier.push(b.getCustomer(), "/queue/tracking", payload);
        }
    }

    private void applyFinalPrice(Booking b, double price) {
        if (price < 0 || price > 500000) {
            throw new IllegalArgumentException("Final price must be between 0 and 500000 INR");
        }
        if (payments.existsByBookingIdAndStatus(b.getId(), PaymentStatus.PAID)) {
            throw new IllegalStateException("Payment is already completed; the amount can no longer be changed");
        }
        b.setFinalPrice(Math.round(price * 100.0) / 100.0);
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String prettyService(Booking b) {
        return b.getServiceType() == ServiceType.ROADSIDE_ASSISTANCE ? "roadside assistance" : "a garage appointment";
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String trim(String s, int max) {
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }
}
