package com.garagepro.service;

import com.garagepro.dto.ApiDtos.ComplaintRequest;
import com.garagepro.dto.ApiDtos.VehicleRequest;
import com.garagepro.entity.*;
import com.garagepro.repository.BookingRepository;
import com.garagepro.repository.ComplaintRepository;
import com.garagepro.repository.VehicleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/** Customer-owned data: saved vehicles and complaints. */
@Service
public class CustomerService {
    private final VehicleRepository vehicles;
    private final BookingRepository bookings;
    private final ComplaintRepository complaints;
    private final CurrentUserService current;
    private final FileStorageService storage;
    private final ViewMapper views;

    public CustomerService(VehicleRepository vehicles, BookingRepository bookings, ComplaintRepository complaints,
                           CurrentUserService current, FileStorageService storage, ViewMapper views) {
        this.vehicles = vehicles;
        this.bookings = bookings;
        this.complaints = complaints;
        this.current = current;
        this.storage = storage;
        this.views = views;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> vehicles() {
        current.require(Role.CUSTOMER);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Vehicle v : vehicles.findByCustomerId(current.get().getId())) out.add(views.vehicle(v));
        return out;
    }

    @Transactional
    public Map<String, Object> addVehicle(VehicleRequest req) {
        current.require(Role.CUSTOMER);
        Vehicle v = new Vehicle();
        v.setCustomer(current.get());
        v.setVehicleType(blankToNull(req.vehicleType()));
        v.setMake(req.make().trim());
        v.setModel(req.model().trim());
        v.setRegistrationNumber(blankToNull(req.registrationNumber()));
        v.setFuelType(blankToNull(req.fuelType()));
        v.setImageUrl(storage.requireTrustedUrl(req.imageUrl()));
        return views.vehicle(vehicles.save(v));
    }

    @Transactional
    public Map<String, Object> deleteVehicle(Long id) {
        current.require(Role.CUSTOMER);
        Vehicle v = vehicles.findByIdAndCustomerId(id, current.get().getId())
                .orElseThrow(() -> new NoSuchElementException("Vehicle not found"));
        if (bookings.findByCustomerIdOrderByCreatedAtDesc(current.get().getId()).stream()
                .anyMatch(b -> b.getVehicle() != null && b.getVehicle().getId().equals(v.getId()))) {
            throw new IllegalStateException("This vehicle is used in past bookings and cannot be deleted");
        }
        vehicles.delete(v);
        return Map.of("message", "Vehicle removed");
    }

    @Transactional
    public Map<String, Object> fileComplaint(ComplaintRequest req) {
        current.require(Role.CUSTOMER);
        AppUser customer = current.get();
        Complaint c = new Complaint();
        c.setCustomer(customer);
        c.setSubject(req.subject().trim());
        c.setDescription(req.description().trim());
        if (req.bookingId() != null) {
            Booking b = bookings.findByIdAndCustomerId(req.bookingId(), customer.getId())
                    .orElseThrow(() -> new NoSuchElementException("Booking not found"));
            c.setBooking(b);
            c.setGarage(b.getGarage());
        }
        return views.complaint(complaints.save(c));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> myComplaints() {
        current.require(Role.CUSTOMER);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Complaint c : complaints.findByCustomerIdOrderByCreatedAtDesc(current.get().getId())) out.add(views.complaint(c));
        return out;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
