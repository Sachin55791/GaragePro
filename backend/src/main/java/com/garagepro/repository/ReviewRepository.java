package com.garagepro.repository;

import com.garagepro.entity.Review;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ReviewRepository extends JpaRepository<Review, Long> {
    List<Review> findByGarageIdOrderByCreatedAtDesc(Long garageId);
    boolean existsByBookingId(Long bookingId);
    List<Review> findAllByOrderByCreatedAtDesc();

    @Query("select avg(r.rating) from Review r where r.garage.id = :garageId")
    Double averageRating(@Param("garageId") Long garageId);

    long countByGarageId(Long garageId);
}
