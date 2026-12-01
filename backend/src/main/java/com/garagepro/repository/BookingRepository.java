package com.garagepro.repository;

import com.garagepro.entity.Booking;
import com.garagepro.entity.BookingStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {
    List<Booking> findByCustomerIdOrderByCreatedAtDesc(Long customerId);
    List<Booking> findByGarageIdOrderByCreatedAtDesc(Long garageId);
    Optional<Booking> findByIdAndCustomerId(Long id, Long customerId);
    Optional<Booking> findByIdAndGarageId(Long id, Long garageId);
    Optional<Booking> findByMechanicAccessToken(String token);
    List<Booking> findAllByOrderByCreatedAtDesc();

    boolean existsByMechanicId(Long mechanicId);
    boolean existsByMechanicIdAndStatusIn(Long mechanicId, Collection<BookingStatus> statuses);
    long countByCustomerIdAndStatusIn(Long customerId, Collection<BookingStatus> statuses);
    long countByStatus(BookingStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Booking b where b.id = :id")
    Optional<Booking> findByIdForUpdate(@Param("id") Long id);
}
