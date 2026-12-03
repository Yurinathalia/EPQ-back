package com.epq.epq_bakend.websocket;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Escucha los cambios publicados por los servicios y, una vez confirmado el
 * commit, avisa a los WebSocket conectados.
 */
@Component
public class NotificationBroadcaster {

    private final NotificationWebSocketHandler handler;

    public NotificationBroadcaster(NotificationWebSocketHandler handler) {
        this.handler = handler;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void alCambiar(NotificationsChangedEvent evento) {
        handler.notificarCambio();
    }
}
