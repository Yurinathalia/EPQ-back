package com.epq.epq_bakend.dto;

/**
 * Notificacion ya resuelta para el panel de la campanita.
 *
 * `id` es la clave estable que el front usa para marcar como leida o
 * descartar (`activity-12`, `absence-7`, `birthday-2026-11-56`).
 * `date` y `expiresAt` viajan como ISO local (`2026-11-30T08:15:00`).
 * `status` es el estado de origen (actividad o ausencia) en crudo; puede ser null.
 */
public record NotificationDto(
        String id,
        String kind,
        String title,
        String detail,
        String date,
        String expiresAt,
        String icon,
        String href,
        String status,
        boolean read) {
}
