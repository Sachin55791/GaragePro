package com.garagepro.repository;

import com.garagepro.entity.Mechanic;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface MechanicRepository extends JpaRepository<Mechanic, Long> {
    List<Mechanic> findByGarageId(Long garageId);
    Optional<Mechanic> findByIdAndGarageId(Long id, Long garageId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from Mechanic m where m.id = :id and m.garage.id = :garageId")
    Optional<Mechanic> findByIdAndGarageIdForUpdate(@Param("id") Long id, @Param("garageId") Long garageId);
}
