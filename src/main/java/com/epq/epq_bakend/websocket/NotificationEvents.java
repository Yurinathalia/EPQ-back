package com.epq.epq_bakend.websocket;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/** Punto unico para avisar que las notificaciones cambiaron. */
@Component
public class NotificationEvents {

    private final ApplicationEventPublisher publisher;

    public NotificationEvents(ApplicationEventPublisher publisher) {
        this.publisher = publisher;
    }

    public void publicar(String origen) {
        publisher.publishEvent(new NotificationsChangedEvent(origen));
    }
}
