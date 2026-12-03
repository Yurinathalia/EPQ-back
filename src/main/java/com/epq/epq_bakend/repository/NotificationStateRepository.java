package com.epq.epq_bakend.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.epq.epq_bakend.entity.NotificationState;

@Repository
public interface NotificationStateRepository extends JpaRepository<NotificationState, Long> {

    List<NotificationState> findByUserId(Long userId);

    Optional<NotificationState> findByUserIdAndNotificationKey(Long userId, String notificationKey);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from NotificationState s where s.dismissedAt < :limite or s.readAt < :limite")
    int deleteEstadosAnteriores(@Param("limite") LocalDateTime limite);
}
