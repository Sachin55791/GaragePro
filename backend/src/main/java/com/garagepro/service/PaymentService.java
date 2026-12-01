package com.garagepro.service;

import com.garagepro.domain.RazorpaySignature;
import com.garagepro.entity.*;
import com.garagepro.repository.BookingRepository;
import com.garagepro.repository.PaymentRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

/**
Razorpay integration. A payment is PAID only after the HMAC signature (order_id|payment_id) has been verified
on the server with the secret key. There is no mock/offline mode: without keys, orders cannot be created.
*/
@Service
public class PaymentService {
private static final double MAX_AMOUNT_INR = 500000.0;

private final PaymentRepository payments;
private final BookingRepository bookings;
private final CurrentUserService currentUser;
private final NotificationService notifications;
private final SettingsService settings;
private final ViewMapper views;
private final ObjectMapper mapper = new ObjectMapper();
private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

@Value("${app.razorpay.key-id:}")
private String keyId;

@Value("${app.razorpay.key-secret:}")
private String keySecret;

public PaymentService(PaymentRepository payments, BookingRepository bookings, CurrentUserService currentUser,
NotificationService notifications, SettingsService settings, ViewMapper views) {
this.payments = payments;
this.bookings = bookings;
this.currentUser = currentUser;
this.notifications = notifications;
this.settings = settings;
this.views = views;
}

public boolean isRazorpayConfigured() {
return keyId != null && !keyId.isBlank() && keySecret != null && !keySecret.isBlank();
}

public Map<String, Object> config() {
Map<String, Object> res = new LinkedHashMap<>();
res.put("razorpayConfigured", isRazorpayConfigured());
res.put("razorpayKeyId", isRazorpayConfigured() ? keyId : "");
res.put("paymentsEnabled", settings.get().isPaymentsEnabled());
res.put("currency", "INR");
return res;
}

@Transactional
public Map<String, Object> createOrder(Long bookingId) {
currentUser.require(Role.CUSTOMER);
AppUser customer = currentUser.get();
if (!settings.get().isPaymentsEnabled()) {
throw new IllegalStateException("Online payments are currently disabled by the administrator");
}
if (!isRazorpayConfigured()) {
throw new IllegalStateException("Payment gateway is not configured on the server (RAZORPAY_KEY_ID / RAZORPAY_KEY_SECRET missing)");
}
Booking booking = bookings.findByIdForUpdate(bookingId)
.orElseThrow(() -> new NoSuchElementException("Booking not found"));
if (!booking.getCustomer().getId().equals(customer.getId())) {
throw new NoSuchElementException("Booking not found");
}
if (booking.getStatus() != BookingStatus.COMPLETED) {
throw new IllegalStateException("Payment is available once the service is COMPLETED");
}
if (payments.existsByBookingIdAndStatus(bookingId, PaymentStatus.PAID)) {
throw new IllegalStateException("Payment has already been completed for booking #" + bookingId);
}

// the amount always comes from the server-side booking, never from the browser
double amount = booking.getFinalPrice() != null ? booking.getFinalPrice()
: (booking.getEstimatedPrice() != null ? booking.getEstimatedPrice() : settings.get().getDefaultServiceFeeInr());
if (amount < 1 || amount > MAX_AMOUNT_INR) {
throw new IllegalStateException("The amount due for this booking is not payable online. Contact the garage.");
}
long paise = Math.round(amount * 100.0);

// reuse a recent unpaid order for the same amount instead of creating a new one on every click
Optional<PaymentRecord> reusable = payments.findFirstByBookingIdAndStatusOrderByCreatedAtDesc(bookingId, PaymentStatus.CREATED)
.filter(p -> Math.abs(p.getAmountInr() - amount) < 0.001)
.filter(p -> Duration.between(p.getCreatedAt(), LocalDateTime.now()).toMinutes() < 30);

PaymentRecord record;
if (reusable.isPresent()) {
record = reusable.get();
} else {
String orderId = createRazorpayOrder(paise, bookingId);
record = new PaymentRecord();
record.setBooking(booking);
record.setCustomer(customer);
record.setAmountInr(amount);
record.setCurrency("INR");
record.setRazorpayOrderId(orderId);
record.setStatus(PaymentStatus.CREATED);
record = payments.save(record);
}

Map<String, Object> res = new LinkedHashMap<>();
res.put("paymentId", record.getId());
res.put("bookingId", booking.getId());
res.put("orderId", record.getRazorpayOrderId());
res.put("amountInr", record.getAmountInr());
res.put("amountPaise", paise);
res.put("currency", "INR");
res.put("razorpayKeyId", keyId);
res.put("customerName", customer.getName());
res.put("customerEmail", customer.getEmail());
res.put("customerPhone", customer.getPhone());
return res;
}

/** Creates the order through the Razorpay Orders REST API (HTTP Basic auth with key id/secret). */
private String createRazorpayOrder(long paise, Long bookingId) {
try {
String body = mapper.writeValueAsString(Map.of(
"amount", paise,
"currency", "INR",
"receipt", "gp_" + bookingId + "_" + System.currentTimeMillis()));
String basic = Base64.getEncoder().encodeToString((keyId + ":" + keySecret).getBytes(StandardCharsets.UTF_8));
HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.razorpay.com/v1/orders"))
.timeout(Duration.ofSeconds(20))
.header("Authorization", "Basic " + basic)
.header("Content-Type", "application/json")
.POST(HttpRequest.BodyPublishers.ofString(body))
.build();
HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
JsonNode json = mapper.readTree(response.body());
if (response.statusCode() / 100 != 2 || !json.hasNonNull("id")) {
String reason = json.path("error").path("description").asText("Razorpay rejected the order");
throw new IllegalStateException("Could not create the payment order: " + reason);
}
return json.get("id").asText();
} catch (InterruptedException ex) {
Thread.currentThread().interrupt();
throw new IllegalStateException("Payment order creation was interrupted");
} catch (IllegalStateException ex) {
throw ex;
} catch (Exception ex) {
throw new IllegalStateException("Payment gateway is temporarily unreachable. Please try again shortly.");
}
}

@Transactional(noRollbackFor = SecurityException.class)
public Map<String, Object> verify(String orderId, String paymentId, String signature, boolean failed, String failureReason) {
currentUser.require(Role.CUSTOMER);
AppUser customer = currentUser.get();
PaymentRecord record = payments.findByOrderIdForUpdate(orderId)
.orElseThrow(() -> new NoSuchElementException("Payment order not found"));
if (!record.getCustomer().getId().equals(customer.getId())) {
throw new NoSuchElementException("Payment order not found"); // do not reveal other users' orders
}
if (record.getStatus() == PaymentStatus.PAID) {
return views.payment(record); // idempotent: repeated verify calls cannot double-process
}

if (failed) {
// a client report can only mark an unpaid order as failed; it can never mark anything PAID
record.setStatus(PaymentStatus.FAILED);
record.setFailureReason(failureReason == null || failureReason.isBlank() ? "Payment failed or was cancelled" : failureReason.trim());
return views.payment(payments.save(record));
}

if (!isRazorpayConfigured()) {
throw new IllegalStateException("Payment gateway is not configured on the server");
}
if (paymentId == null || paymentId.isBlank() || signature == null || signature.isBlank()) {
throw new IllegalArgumentException("Razorpay payment ID and signature are required");
}
if (!RazorpaySignature.verify(orderId, paymentId.trim(), signature, keySecret)) {
record.setStatus(PaymentStatus.FAILED);
record.setFailureReason("Payment signature verification failed");
payments.save(record);
throw new SecurityException("Payment signature verification failed");
}

Booking booking = bookings.findByIdForUpdate(record.getBooking().getId())
.orElseThrow(() -> new NoSuchElementException("Booking not found"));
if (payments.existsByBookingIdAndStatus(booking.getId(), PaymentStatus.PAID)) {
throw new IllegalStateException("This booking has already been paid");
}
record.setRazorpayPaymentId(paymentId.trim());
record.setRazorpaySignature(signature.trim());
record.setFailureReason(null);
record.setStatus(PaymentStatus.PAID);
record.setPaidAt(LocalDateTime.now());
PaymentRecord saved = payments.save(record);

notifications.send(booking.getGarage().getOwner(), "Payment received",
"INR " + saved.getAmountInr() + " received for request #" + booking.getId());
notifications.send(customer, "Payment successful",
"Receipt " + String.format("GP-%06d", saved.getId()) + " for request #" + booking.getId());
return views.payment(saved);
}

@Transactional(readOnly = true)
public List<Map<String, Object>> myPayments() {
currentUser.require(Role.CUSTOMER);
List<Map<String, Object>> out = new ArrayList<>();
for (PaymentRecord p : payments.findByCustomerIdOrderByCreatedAtDesc(currentUser.get().getId())) {
out.add(views.payment(p));
}
return out;
}

@Transactional(readOnly = true)
public Map<String, Object> receipt(Long paymentId) {
currentUser.require(Role.CUSTOMER);
AppUser customer = currentUser.get();
PaymentRecord p = payments.findByIdAndCustomerId(paymentId, customer.getId())
.orElseThrow(() -> new NoSuchElementException("Payment not found"));
if (p.getStatus() != PaymentStatus.PAID) {
throw new IllegalStateException("A receipt is only available for successful payments");
}
Map<String, Object> res = new LinkedHashMap<>(views.payment(p));
res.put("customerName", customer.getName());
res.put("customerEmail", customer.getEmail());
res.put("garageAddress", p.getBooking().getGarage().getAddress());
res.put("garagePhone", p.getBooking().getGarage().getPhone());
res.put("service", p.getBooking().getRequestedService());
return res;
}
}
