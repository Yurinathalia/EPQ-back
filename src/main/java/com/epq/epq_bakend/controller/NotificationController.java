package com.epq.epq_bakend.controller;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.epq.epq_bakend.dto.NotificationDto;
import com.epq.epq_bakend.service.NotificationService;

/**
 * Panel de la campanita. Cada operacion devuelve la lista ya actualizada para
 * que el front no tenga que pedirla dos veces.
 */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    public List<NotificationDto> listar(@AuthenticationPrincipal Jwt jwt) {
        return notificationService.listar(usuario(jwt));
    }

    @PostMapping("/{key}/read")
    public List<NotificationDto> marcarLeida(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("key") String key) {
        return notificationService.marcarLeida(usuario(jwt), key);
    }

    @PostMapping("/read-all")
    public List<NotificationDto> marcarTodasLeidas(@AuthenticationPrincipal Jwt jwt) {
        return notificationService.marcarTodasLeidas(usuario(jwt));
    }

    @DeleteMapping
    public List<NotificationDto> descartarTodas(@AuthenticationPrincipal Jwt jwt) {
        return notificationService.descartarTodas(usuario(jwt));
    }

    @DeleteMapping("/{key}")
    public List<NotificationDto> descartar(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("key") String key) {
        return notificationService.descartar(usuario(jwt), key);
    }

    private Long usuario(Jwt jwt) {
        if (jwt == null || jwt.getSubject() == null) {
            throw new IllegalArgumentException("No se pudo identificar al usuario autenticado.");
        }
        return Long.valueOf(jwt.getSubject());
    }
}
