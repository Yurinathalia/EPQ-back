package com.epq.epq_bakend.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import com.epq.epq_bakend.common.exeption.ApiException;

/**
 * Cliente para el envío de correos transaccionales mediante la API de Resend
 * (https://resend.com/docs/api-reference/emails/send-email).
 */
@Service
public class ResendMailService {

    private static final Logger log = LoggerFactory.getLogger(ResendMailService.class);

    private final RestClient restClient;

    @Value("${resend.api.key:}")
    private String apiKey;

    @Value("${app.mail.from:}")
    private String remitente;

    @Value("${app.mail.enabled:false}")
    private boolean correoHabilitado;

    @Autowired
    public ResendMailService(@Value("${resend.api.url:https://api.resend.com}") String apiUrl) {
        this(RestClient.builder(), apiUrl);
    }

    ResendMailService(RestClient.Builder builder, String apiUrl) {
        this.restClient = builder.baseUrl(apiUrl).build();
    }

    public boolean isConfigured() {
        return correoHabilitado && remitente != null && !remitente.isBlank()
                && apiKey != null && !apiKey.isBlank();
    }

    public String sendText(String destino, String asunto, String texto) {
        return send(new ResendEmail(destino, asunto, null, texto, List.of()));
    }

    public String sendHtml(String destino, String asunto, String html, List<ResendAttachment> adjuntos) {
        return send(new ResendEmail(destino, asunto, html, null, adjuntos == null ? List.of() : adjuntos));
    }

    public String send(ResendEmail email) {
        if (!correoHabilitado) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "El servicio de correo está deshabilitado.");
        }
        if (remitente == null || remitente.isBlank() || apiKey == null || apiKey.isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "El servicio de correo no está configurado.");
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("from", remitente);
        body.put("to", List.of(email.to()));
        body.put("subject", email.subject());
        if (email.html() != null) {
            body.put("html", email.html());
        }
        if (email.text() != null) {
            body.put("text", email.text());
        }
        if (email.attachments() != null && !email.attachments().isEmpty()) {
            List<Map<String, Object>> adjuntos = new ArrayList<>();
            for (ResendAttachment a : email.attachments()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("filename", a.filename());
                item.put("content", a.content());
                if (a.contentType() != null) {
                    item.put("content_type", a.contentType());
                }
                if (a.contentId() != null) {
                    item.put("content_id", a.contentId());
                }
                adjuntos.add(item);
            }
            body.put("attachments", adjuntos);
        }

        try {
            ResendResponse response = restClient.post()
                    .uri("/emails")
                    .header("Authorization", "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(ResendResponse.class);
            log.info("Correo enviado mediante Resend.");
            return response != null ? response.id() : null;
        } catch (RestClientResponseException ex) {
            log.error("Resend rechazó el envío de correo (HTTP {}): {}",
                    ex.getStatusCode().value(), ex.getResponseBodyAsString());
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "No se pudo enviar el correo. Revisa la configuración de Resend e inténtalo de nuevo.");
        } catch (RestClientException ex) {
            log.error("No se pudo contactar con Resend.", ex);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "No se pudo enviar el correo. Revisa la configuración de Resend e inténtalo de nuevo.");
        }
    }

    public record ResendEmail(String to, String subject, String html, String text,
            List<ResendAttachment> attachments) {
    }

    public record ResendAttachment(String filename, String content, String contentType, String contentId) {
    }

    private record ResendResponse(String id) {
    }
}
