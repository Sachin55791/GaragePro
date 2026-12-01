package com.garagepro.controller;

import com.garagepro.dto.ApiDtos.PaymentOrderRequest;
import com.garagepro.dto.ApiDtos.PaymentVerifyRequest;
import com.garagepro.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {
    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @GetMapping("/config")
    public Map<String, Object> config() {
        return paymentService.config();
    }

    @PostMapping("/order")
    public Map<String, Object> createOrder(@Valid @RequestBody PaymentOrderRequest req) {
        return paymentService.createOrder(req.bookingId());
    }

    @PostMapping("/verify")
    public Map<String, Object> verify(@Valid @RequestBody PaymentVerifyRequest req) {
        return paymentService.verify(req.razorpayOrderId(), req.razorpayPaymentId(), req.razorpaySignature(),
                req.failed(), req.failureReason());
    }

    @GetMapping("/history")
    public List<Map<String, Object>> history() {
        return paymentService.myPayments();
    }

    @GetMapping("/{id}/receipt")
    public Map<String, Object> receipt(@PathVariable Long id) {
        return paymentService.receipt(id);
    }
}
