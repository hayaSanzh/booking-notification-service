package com.notification.repository;

import com.notification.entity.Notification;
import com.notification.entity.NotificationChannel;
import com.notification.entity.NotificationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    Optional<Notification> findByEventId(UUID eventId);

    boolean existsByEventIdAndStatus(UUID eventId, NotificationStatus status);

    @Query("SELECT n FROM Notification n WHERE " +
            "(:status IS NULL OR n.status = :status) AND " +
            "(:channel IS NULL OR n.channel = :channel) AND " +
            "(:dateFrom IS NULL OR n.createdAt >= :dateFrom) AND " +
            "(:dateTo IS NULL OR n.createdAt <= :dateTo)")
    Page<Notification> findWithFilters(
            @Param("status") NotificationStatus status,
            @Param("channel") NotificationChannel channel,
            @Param("dateFrom") LocalDateTime dateFrom,
            @Param("dateTo") LocalDateTime dateTo,
            Pageable pageable
    );
}
