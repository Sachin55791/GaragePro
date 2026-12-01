package com.garagepro.repository;

import com.garagepro.entity.Garage;
import com.garagepro.entity.GarageStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GarageRepository extends JpaRepository<Garage, Long> {
    List<Garage> findByStatus(GarageStatus status);
    long countByStatus(GarageStatus status);
    Optional<Garage> findFirstByOwnerId(Long ownerId);
    List<Garage> findAllByOrderByCreatedAtDesc();
}
