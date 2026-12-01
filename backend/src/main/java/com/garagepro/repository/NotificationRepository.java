package com.garagepro.repository;

import com.garagepro.entity.AppNotification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface NotificationRepository extends JpaRepository<AppNotification, Long> {
    List<AppNotification> findTop100ByRecipientIdOrderByCreatedAtDesc(Long recipientId);
    long countByRecipientIdAndReadFlagFalse(Long recipientId);

    @Modifying
    @Query("update AppNotification n set n.readFlag = true where n.recipient.id = :recipientId and n.readFlag = false")
    int markAllRead(@Param("recipientId") Long recipientId);
}
