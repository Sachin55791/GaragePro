package com.garagepro.service;

import com.garagepro.entity.*;
import com.garagepro.repository.PaymentRepository;
import com.garagepro.repository.ReviewRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Converts entities to API views. Entities are never serialised directly, so password hashes,
 * other users' contact details and internal fields cannot leak through the API.
 */
@Component
public class ViewMapper {
    public enum Audience { CUSTOMER, OWNER, ADMIN }

    private final PaymentRepository payments;
    private final ReviewRepository reviews;

    public ViewMapper(PaymentRepository payments, ReviewRepository reviews) {
        this.payments = payments;
        this.reviews = reviews;
    }

    public Map<String, Object> user(AppUser u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("name", u.getName());
        m.put("email", u.getEmail());
        m.put("phone", u.getPhone());
        m.put("role", u.getRole().name());
        m.put("active", u.isActive());
        m.put("createdAt", u.getCreatedAt());
        return m;
    }

    public Map<String, Object> vehicle(Vehicle v) {
        if (v == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", v.getId());
        m.put("vehicleType", v.getVehicleType());
        m.put("make", v.getMake());
        m.put("model", v.getModel());
        m.put("registrationNumber", v.getRegistrationNumber());
        m.put("fuelType", v.getFuelType());
        m.put("imageUrl", v.getImageUrl());
        return m;
    }

    public Map<String, Object> mechanic(Mechanic mech, boolean includeLocation) {
        if (mech == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", mech.getId());
        m.put("name", mech.getName());
        m.put("phone", mech.getPhone());
        m.put("skills", mech.getSkills());
        m.put("photoUrl", mech.getPhotoUrl());
        m.put("active", mech.isActive());
        if (includeLocation) {
            m.put("currentLatitude", mech.getCurrentLatitude());
            m.put("currentLongitude", mech.getCurrentLongitude());
            m.put("liveTrackingEnabled", mech.isLiveTrackingEnabled());
            m.put("lastLocationUpdatedAt", mech.getLastLocationUpdatedAt());
        }
        return m;
    }

    /** Public garage card (safe for any logged-in customer: no owner PII, documents or admin notes). */
    public Map<String, Object> garagePublic(Garage g) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", g.getId());
        m.put("name", g.getName());
        m.put("description", g.getDescription() == null ? "" : g.getDescription());
        m.put("address", g.getAddress());
        m.put("city", g.getCity() == null ? "" : g.getCity());
        m.put("state", g.getState() == null ? "" : g.getState());
        m.put("phone", g.getPhone() == null ? "" : g.getPhone());
        m.put("workingHours", g.getWorkingHours() == null || g.getWorkingHours().isBlank() ? "Not specified" : g.getWorkingHours());
        m.put("services", g.getServices() == null ? "" : g.getServices());
        m.put("imageUrl", g.getImageUrl() == null ? "" : g.getImageUrl());
        m.put("workshopImages", splitCsv(g.getWorkshopImages()));
        m.put("latitude", g.getLatitude());
        m.put("longitude", g.getLongitude());
        Double avg = reviews.averageRating(g.getId());
        m.put("averageRating", avg == null ? 0.0 : Math.round(avg * 10.0) / 10.0);
        m.put("reviewCount", reviews.countByGarageId(g.getId()));
        return m;
    }

    /** Full garage record for its own owner and the Super Admin. */
    public Map<String, Object> garagePrivate(Garage g, boolean includeOwner) {
        Map<String, Object> m = garagePublic(g);
        m.put("status", g.getStatus().name());
        m.put("adminNote", g.getAdminNote());
        m.put("documentUrl", g.getDocumentUrl());
        m.put("workshopImagesRaw", g.getWorkshopImages() == null ? "" : g.getWorkshopImages());
        m.put("createdAt", g.getCreatedAt());
        if (includeOwner && g.getOwner() != null) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", g.getOwner().getId());
            o.put("name", g.getOwner().getName());
            o.put("email", g.getOwner().getEmail());
            o.put("phone", g.getOwner().getPhone());
            o.put("active", g.getOwner().isActive());
            m.put("owner", o);
        }
        return m;
    }

    public Map<String, Object> booking(Booking b, Audience audience) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", b.getId());
        m.put("status", b.getStatus().name());
        m.put("serviceType", b.getServiceType().name());
        m.put("requestedService", b.getRequestedService());
        m.put("problemDescription", b.getProblemDescription());
        m.put("customerAddress", b.getCustomerAddress());
        m.put("latitude", b.getLatitude());
        m.put("longitude", b.getLongitude());
        m.put("photoUrl", b.getPhotoUrl());
        m.put("estimatedArrival", b.getEstimatedArrival());
        m.put("estimatedPrice", b.getEstimatedPrice());
        m.put("finalPrice", b.getFinalPrice());
        m.put("amountDueInr", b.getFinalPrice() != null ? b.getFinalPrice() : b.getEstimatedPrice());
        m.put("ownerNote", b.getOwnerNote());
        m.put("createdAt", b.getCreatedAt());
        m.put("updatedAt", b.getUpdatedAt());
        m.put("liveTrackingEnabled", b.isLiveTrackingEnabled());
        m.put("paid", payments.existsByBookingIdAndStatus(b.getId(), PaymentStatus.PAID));
        m.put("reviewed", reviews.existsByBookingId(b.getId()));

        boolean showMechanicPosition = audience != Audience.CUSTOMER || b.isLiveTrackingEnabled();
        if (showMechanicPosition) {
            m.put("mechanicLatitude", b.getMechanicLatitude());
            m.put("mechanicLongitude", b.getMechanicLongitude());
            m.put("mechanicLocationUpdatedAt", b.getMechanicLocationUpdatedAt());
        }

        Map<String, Object> customer = new LinkedHashMap<>();
        customer.put("id", b.getCustomer().getId());
        customer.put("name", b.getCustomer().getName());
        if (audience != Audience.CUSTOMER) {
            customer.put("phone", b.getCustomer().getPhone());
        }
        if (audience == Audience.ADMIN) {
            customer.put("email", b.getCustomer().getEmail());
        }
        m.put("customer", customer);

        Garage g = b.getGarage();
        Map<String, Object> garage = new LinkedHashMap<>();
        garage.put("id", g.getId());
        garage.put("name", g.getName());
        garage.put("phone", g.getPhone());
        garage.put("address", g.getAddress());
        garage.put("latitude", g.getLatitude());
        garage.put("longitude", g.getLongitude());
        m.put("garage", garage);

        m.put("vehicle", vehicle(b.getVehicle()));
        m.put("mechanic", b.getMechanic() == null ? null : mechanic(b.getMechanic(), false));
        if (audience == Audience.OWNER && b.getMechanicAccessToken() != null && !isClosed(b.getStatus())) {
            m.put("mechanicLinkToken", b.getMechanicAccessToken());
        }
        return m;
    }

    private boolean isClosed(BookingStatus s) {
        return s == BookingStatus.COMPLETED || s == BookingStatus.CANCELLED || s == BookingStatus.REJECTED;
    }

    public Map<String, Object> review(Review r, boolean showFullCustomerName, boolean includeGarage) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.getId());
        m.put("rating", r.getRating());
        m.put("comment", r.getComment());
        m.put("createdAt", r.getCreatedAt());
        m.put("bookingId", r.getBooking().getId());
        String name = r.getCustomer().getName();
        m.put("customerName", showFullCustomerName ? name : firstName(name));
        if (includeGarage) {
            m.put("garageName", r.getGarage().getName());
            m.put("garageId", r.getGarage().getId());
        }
        return m;
    }

    public Map<String, Object> payment(PaymentRecord p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("receiptNumber", String.format("GP-%06d", p.getId()));
        m.put("bookingId", p.getBooking().getId());
        m.put("garageName", p.getBooking().getGarage().getName());
        m.put("amountInr", p.getAmountInr());
        m.put("currency", p.getCurrency());
        m.put("status", p.getStatus().name());
        m.put("razorpayOrderId", p.getRazorpayOrderId());
        m.put("razorpayPaymentId", p.getRazorpayPaymentId());
        m.put("failureReason", p.getFailureReason());
        m.put("createdAt", p.getCreatedAt());
        m.put("paidAt", p.getPaidAt());
        return m;
    }

    public Map<String, Object> complaint(Complaint c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("subject", c.getSubject());
        m.put("description", c.getDescription());
        m.put("status", c.getStatus().name());
        m.put("adminResponse", c.getAdminResponse());
        m.put("createdAt", c.getCreatedAt());
        m.put("resolvedAt", c.getResolvedAt());
        m.put("bookingId", c.getBooking() == null ? null : c.getBooking().getId());
        m.put("garageName", c.getGarage() == null ? null : c.getGarage().getName());
        m.put("customerName", c.getCustomer().getName());
        m.put("customerEmail", c.getCustomer().getEmail());
        return m;
    }

    public Map<String, Object> notification(AppNotification n) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", n.getId());
        m.put("title", n.getTitle());
        m.put("message", n.getMessage());
        m.put("readFlag", n.isReadFlag());
        m.put("createdAt", n.getCreatedAt());
        return m;
    }

    private static String firstName(String full) {
        if (full == null || full.isBlank()) return "Customer";
        String[] parts = full.trim().split("\\s+");
        return parts[0];
    }

    private static List<String> splitCsv(String csv) {
        List<String> out = new ArrayList<>();
        if (csv == null) return out;
        for (String s : csv.split(",")) {
            if (!s.isBlank()) out.add(s.trim());
        }
        return out;
    }
}
