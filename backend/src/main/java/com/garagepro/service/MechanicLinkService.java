package com.garagepro.service;

import com.garagepro.domain.BookingStateMachine;
import com.garagepro.domain.SlidingWindowLimiter;
import com.garagepro.dto.ApiDtos.LocationRequest;
import com.garagepro.entity.Booking;
import com.garagepro.entity.BookingStatus;
import com.garagepro.exception.TooManyRequestsException;
import com.garagepro.repository.BookingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Lets the assigned mechanic (who has no account) see the job and report progress/GPS through a private,
 * unguessable per-assignment link generated when the owner assigns the mechanic.
 */
@Service
public class MechanicLinkService {
    private final BookingRepository bookings;
    private final BookingService bookingService;
    private final NotificationService notifier;
    private final SettingsService settings;
    private final SlidingWindowLimiter limiter = new SlidingWindowLimiter(60, 60_000L);

    public MechanicLinkService(BookingRepository bookings, BookingService bookingService,
                               NotificationService notifier, SettingsService settings) {
        this.bookings = bookings;
        this.bookingService = bookingService;
        this.notifier = notifier;
        this.settings = settings;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> view(String token) {
        Booking b = find(token, false);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("bookingId", b.getId());
        res.put("status", b.getStatus().name());
        boolean closed = BookingStateMachine.isTerminal(b.getStatus());
        res.put("closed", closed);
        res.put("mechanicName", b.getMechanic() == null ? null : b.getMechanic().getName());
        res.put("garageName", b.getGarage().getName());
        if (closed) {
            return res; // no customer details once the job is over
        }
        res.put("customerName", b.getCustomer().getName());
        res.put("customerPhone", b.getCustomer().getPhone());
        res.put("customerAddress", b.getCustomerAddress());
        res.put("customerLatitude", b.getLatitude());
        res.put("customerLongitude", b.getLongitude());
        res.put("problemDescription", b.getProblemDescription());
        res.put("requestedService", b.getRequestedService());
        res.put("photoUrl", b.getPhotoUrl());
        if (b.getVehicle() != null) {
            res.put("vehicle", (b.getVehicle().getMake() + " " + b.getVehicle().getModel()).trim()
                    + (b.getVehicle().getRegistrationNumber() == null ? "" : " [" + b.getVehicle().getRegistrationNumber() + "]"));
        }
        res.put("nextStatus", nextStatus(b.getStatus()));
        res.put("liveTrackingAllowed", settings.get().isLiveTrackingEnabled());
        return res;
    }

    @Transactional
    public Map<String, Object> updateStatus(String token, BookingStatus target, String note) {
        Booking locked = lockByToken(token);
        if (!BookingStateMachine.PROGRESS_TARGETS.contains(target)) {
            throw new IllegalArgumentException("Mechanics can only report ON_THE_WAY, ARRIVED, IN_PROGRESS or COMPLETED");
        }
        bookingService.transition(locked, target, note, null, false);
        notifier.send(locked.getGarage().getOwner(), "Mechanic update",
                (locked.getMechanic() == null ? "Mechanic" : locked.getMechanic().getName())
                        + " set request #" + locked.getId() + " to " + target.name().replace('_', ' '));
        return Map.of("status", locked.getStatus().name(), "nextStatus", String.valueOf(nextStatus(locked.getStatus())));
    }

    @Transactional
    public Map<String, Object> updateLocation(String token, LocationRequest req) {
        Booking b = lockByToken(token);
        bookingService.recordLocation(b.getMechanic(), b, req.latitude(), req.longitude());
        return Map.of("message", "Location shared");
    }

    private Booking lockByToken(String token) {
        Booking b = find(token, true);
        if (BookingStateMachine.isTerminal(b.getStatus())) {
            throw new IllegalStateException("This job is closed");
        }
        // re-read under a row lock so concurrent updates from owner and mechanic serialise
        return bookings.findByIdForUpdate(b.getId()).orElseThrow(() -> new NoSuchElementException("Job not found"));
    }

    private Booking find(String token, boolean rateLimited) {
        if (token == null || token.length() < 20 || token.length() > 100) {
            throw new NoSuchElementException("This mechanic link is invalid or has expired");
        }
        if (rateLimited && !limiter.tryAcquire(token, System.currentTimeMillis())) {
            throw new TooManyRequestsException("Too many updates. Please slow down.");
        }
        Booking b = bookings.findByMechanicAccessToken(token)
                .orElseThrow(() -> new NoSuchElementException("This mechanic link is invalid or has expired"));
        if (b.getMechanic() == null) {
            throw new NoSuchElementException("This mechanic link is invalid or has expired");
        }
        return b;
    }

    private static BookingStatus nextStatus(BookingStatus s) {
        return switch (s) {
            case MECHANIC_ASSIGNED -> BookingStatus.ON_THE_WAY;
            case ON_THE_WAY -> BookingStatus.ARRIVED;
            case ARRIVED -> BookingStatus.IN_PROGRESS;
            case IN_PROGRESS -> BookingStatus.COMPLETED;
            default -> null;
        };
    }
}
