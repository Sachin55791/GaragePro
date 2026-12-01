package com.garagepro.service;

import com.garagepro.entity.*;
import com.garagepro.repository.BookingRepository;
import com.garagepro.repository.PaymentRepository;
import com.garagepro.repository.ReviewRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/** Garage owner earnings and review feeds (scoped to the owner's own garage). */
@Service
public class OwnerReportService {
    private final GarageService garageService;
    private final PaymentRepository payments;
    private final BookingRepository bookings;
    private final ReviewRepository reviews;
    private final ViewMapper views;

    public OwnerReportService(GarageService garageService, PaymentRepository payments, BookingRepository bookings,
                              ReviewRepository reviews, ViewMapper views) {
        this.garageService = garageService;
        this.payments = payments;
        this.bookings = bookings;
        this.reviews = reviews;
        this.views = views;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> earnings() {
        Garage g = garageService.ownerGarage();
        List<Map<String, Object>> paid = new ArrayList<>();
        double total = 0;
        for (PaymentRecord p : payments.findByBookingGarageIdOrderByCreatedAtDesc(g.getId())) {
            if (p.getStatus() == PaymentStatus.PAID) {
                paid.add(views.payment(p));
                total += p.getAmountInr();
            }
        }
        long completed = bookings.findByGarageIdOrderByCreatedAtDesc(g.getId()).stream()
                .filter(b -> b.getStatus() == BookingStatus.COMPLETED).count();
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("totalPaidEarningsInr", Math.round(total * 100.0) / 100.0);
        res.put("paidTransactionCount", paid.size());
        res.put("completedBookings", completed);
        res.put("payments", paid);
        return res;
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> reviews() {
        Garage g = garageService.ownerGarage();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Review r : reviews.findByGarageIdOrderByCreatedAtDesc(g.getId())) out.add(views.review(r, false, false));
        return out;
    }
}
