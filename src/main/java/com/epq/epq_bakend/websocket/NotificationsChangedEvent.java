package com.epq.epq_bakend.websocket;

/**
 * Se publica cuando cambia una fuente de notificaciones (actividad o ausencia).
 * Se entrega despues del commit para que el cliente pueda recargar sin leer
 * datos a medio guardar.
 */
public record NotificationsChangedEvent(String origen) {
}
