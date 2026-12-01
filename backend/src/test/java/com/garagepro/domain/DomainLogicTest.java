package com.garagepro.domain;

import com.garagepro.entity.BookingStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DomainLogicTest {

    @Test
    void happyPathIsAllowedInOrder() {
        BookingStatus[] flow = {BookingStatus.REQUESTED, BookingStatus.ACCEPTED, BookingStatus.MECHANIC_ASSIGNED,
                BookingStatus.ON_THE_WAY, BookingStatus.ARRIVED, BookingStatus.IN_PROGRESS, BookingStatus.COMPLETED};
        for (int i = 0; i < flow.length - 1; i++) {
            assertTrue(BookingStateMachine.canTransition(flow[i], flow[i + 1]), flow[i] + " -> " + flow[i + 1]);
        }
    }

    @Test
    void invalidTransitionsAreRejected() {
        assertFalse(BookingStateMachine.canTransition(BookingStatus.REQUESTED, BookingStatus.COMPLETED));
        assertFalse(BookingStateMachine.canTransition(BookingStatus.ACCEPTED, BookingStatus.ON_THE_WAY));
        assertFalse(BookingStateMachine.canTransition(BookingStatus.ON_THE_WAY, BookingStatus.IN_PROGRESS));
        assertFalse(BookingStateMachine.canTransition(BookingStatus.COMPLETED, BookingStatus.IN_PROGRESS));
        assertFalse(BookingStateMachine.canTransition(BookingStatus.REJECTED, BookingStatus.ACCEPTED));
        assertFalse(BookingStateMachine.canTransition(BookingStatus.CANCELLED, BookingStatus.REQUESTED));
        assertFalse(BookingStateMachine.canTransition(BookingStatus.ACCEPTED, BookingStatus.ACCEPTED));
    }

    @Test
    void cancellationRules() {
        assertTrue(BookingStateMachine.customerMayCancel(BookingStatus.REQUESTED));
        assertTrue(BookingStateMachine.customerMayCancel(BookingStatus.MECHANIC_ASSIGNED));
        assertFalse(BookingStateMachine.customerMayCancel(BookingStatus.ON_THE_WAY));
        assertFalse(BookingStateMachine.customerMayCancel(BookingStatus.COMPLETED));
    }

    @Test
    void haversineDistance() {
        assertEquals(0.0, GeoUtils.distanceKm(28.4, 77.3, 28.4, 77.3), 1e-9);
        // Delhi -> Mumbai is roughly 1150 km
        assertEquals(1150, GeoUtils.distanceKm(28.6139, 77.2090, 19.0760, 72.8777), 25);
        assertTrue(GeoUtils.validLatitude(90.0));
        assertFalse(GeoUtils.validLatitude(91.0));
        assertFalse(GeoUtils.validLongitude(null));
    }

    @Test
    void razorpaySignatureRoundTrip() {
        String sig = RazorpaySignature.compute("order_1", "pay_1", "secret");
        assertTrue(RazorpaySignature.verify("order_1", "pay_1", sig, "secret"));
        assertFalse(RazorpaySignature.verify("order_1", "pay_2", sig, "secret"));
        assertFalse(RazorpaySignature.verify("order_1", "pay_1", "test_sig_anything", "secret"));
        assertFalse(RazorpaySignature.verify("order_1", "pay_1", sig, "other"));
    }

    @Test
    void imageSnifferChecksRealHeaders() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
        byte[] jpg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0, 0, 0, 0, 0, 0, 0};
        byte[] text = "<script>alert(1)</script>".getBytes();
        assertEquals("png", ImageSniffer.detect(png));
        assertEquals("jpg", ImageSniffer.detect(jpg));
        assertNull(ImageSniffer.detect(text));
    }

    @Test
    void passwordPolicy() {
        assertNotNull(PasswordPolicy.violation("short1"));
        assertNotNull(PasswordPolicy.violation("onlyletters"));
        assertNotNull(PasswordPolicy.violation("12345678"));
        assertNull(PasswordPolicy.violation("goodpass1"));
    }

    @Test
    void limiterBlocksAfterBudget() {
        SlidingWindowLimiter l = new SlidingWindowLimiter(3, 1000);
        assertTrue(l.tryAcquire("k", 0));
        assertTrue(l.tryAcquire("k", 10));
        assertTrue(l.tryAcquire("k", 20));
        assertFalse(l.tryAcquire("k", 30));
        assertTrue(l.isBlocked("k", 30));
        assertTrue(l.tryAcquire("k", 2000));
    }
}
