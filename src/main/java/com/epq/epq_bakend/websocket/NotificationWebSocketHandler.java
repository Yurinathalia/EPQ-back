package com.epq.epq_bakend.websocket;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * Mantiene las conexiones WebSocket de la campanita y les avisa cuando hay
 * notificaciones nuevas o cambios. Solo se envia un ping de tipo
 * `notifications-changed`; la lista la vuelve a pedir el front a
 * `GET /api/notifications`.
 */
@Component
public class NotificationWebSocketHandler extends TextWebSocketHandler {

    public static final String MENSAJE_CAMBIO = "{\"type\":\"notifications-changed\"}";

    private static final Logger log = LoggerFactory.getLogger(NotificationWebSocketHandler.class);

    private final Set<WebSocketSession> sesiones = ConcurrentHashMap.newKeySet();

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sesiones.add(session);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sesiones.remove(session);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        sesiones.remove(session);
        cerrar(session);
    }

    /** Envia el aviso a todas las sesiones abiertas y purga las que fallaron. */
    public void notificarCambio() {
        TextMessage mensaje = new TextMessage(MENSAJE_CAMBIO);
        for (WebSocketSession session : sesiones) {
            if (!session.isOpen()) {
                sesiones.remove(session);
                continue;
            }
            try {
                // sendMessage no es seguro entre hilos para una misma sesion.
                synchronized (session) {
                    session.sendMessage(mensaje);
                }
            } catch (IOException | IllegalStateException ex) {
                sesiones.remove(session);
                cerrar(session);
                log.debug("WebSocket de notificaciones cerrado: {}", ex.getMessage());
            }
        }
    }

    public int conexionesActivas() {
        return sesiones.size();
    }

    private void cerrar(WebSocketSession session) {
        try {
            session.close(CloseStatus.SERVER_ERROR);
        } catch (IOException ignored) {
            // la sesion ya estaba cerrada
        }
    }
}
