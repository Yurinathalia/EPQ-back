package com.epq.epq_bakend.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * Estado por usuario de una notificacion de la campanita.
 *
 * Las notificaciones NO se guardan como filas: se derivan de activity,
 * employee_absence y de los cumpleanos del mes. Esta tabla solo recuerda,
 * para cada usuario, que notificacion marco como leida y cual descarto.
 * La clave (`notification_key`) es estable, p. ej. `activity-12`.
 */
@Entity
@Table(
        name = "notification_state",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_notification_state_user_key",
                columnNames = { "user_id", "notification_key" }))
public class NotificationState {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "notification_key", nullable = false, length = 190)
    private String notificationKey;

    @Column(name = "read_at")
    private LocalDateTime readAt;

    @Column(name = "dismissed_at")
    private LocalDateTime dismissedAt;

    protected NotificationState() {
        // requerido por JPA
    }

    public NotificationState(Long userId, String notificationKey) {
        this.userId = userId;
        this.notificationKey = notificationKey;
    }

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getNotificationKey() {
        return notificationKey;
    }

    public void setNotificationKey(String notificationKey) {
        this.notificationKey = notificationKey;
    }

    public LocalDateTime getReadAt() {
        return readAt;
    }

    public void setReadAt(LocalDateTime readAt) {
        this.readAt = readAt;
    }

    public LocalDateTime getDismissedAt() {
        return dismissedAt;
    }

    public void setDismissedAt(LocalDateTime dismissedAt) {
        this.dismissedAt = dismissedAt;
    }
}
