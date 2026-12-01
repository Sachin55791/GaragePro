package com.garagepro.repository;

import com.garagepro.entity.PaymentRecord;
import com.garagepro.entity.PaymentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<PaymentRecord, Long> {
    List<PaymentRecord> findByCustomerIdOrderByCreatedAtDesc(Long customerId);
    List<PaymentRecord> findByBookingGarageIdOrderByCreatedAtDesc(Long garageId);
    Optional<PaymentRecord> findByIdAndCustomerId(Long id, Long customerId);
    boolean existsByBookingIdAndStatus(Long bookingId, PaymentStatus status);
    Optional<PaymentRecord> findFirstByBookingIdAndStatusOrderByCreatedAtDesc(Long bookingId, PaymentStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PaymentRecord p where p.razorpayOrderId = :orderId")
    Optional<PaymentRecord> findByOrderIdForUpdate(@Param("orderId") String orderId);
}
