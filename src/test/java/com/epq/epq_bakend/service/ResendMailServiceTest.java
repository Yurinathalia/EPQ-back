package com.epq.epq_bakend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.epq.epq_bakend.common.exeption.ApiException;

class ResendMailServiceTest {

    private MockRestServiceServer server;
    private ResendMailService service;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new ResendMailService(builder, "https://api.resend.com");
        ReflectionTestUtils.setField(service, "apiKey", "re_test_key");
        ReflectionTestUtils.setField(service, "remitente", "EPQ <no-reply@epq.com>");
        ReflectionTestUtils.setField(service, "correoHabilitado", true);
    }

    @Test
    void enviaHtmlConAdjuntoInline() {
        server.expect(requestTo("https://api.resend.com/emails"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer re_test_key"))
                .andExpect(jsonPath("$.from").value("EPQ <no-reply@epq.com>"))
                .andExpect(jsonPath("$.to[0]").value("persona@ejemplo.com"))
                .andExpect(jsonPath("$.subject").value("Feliz cumpleaños"))
                .andExpect(jsonPath("$.html").value("<p>Hola</p>"))
                .andExpect(jsonPath("$.attachments[0].content_id").value("birthdayImage"))
                .andExpect(jsonPath("$.attachments[0].content_type").value("image/png"))
                .andRespond(withSuccess("{\"id\":\"email_123\"}", MediaType.APPLICATION_JSON));

        String id = service.sendHtml("persona@ejemplo.com", "Feliz cumpleaños", "<p>Hola</p>",
                List.of(new ResendMailService.ResendAttachment(
                        "birthdayImage.png", "aG9sYQ==", "image/png", "birthdayImage")));

        assertEquals("email_123", id);
        server.verify();
    }

    @Test
    void enviaTextoPlano() {
        server.expect(requestTo("https://api.resend.com/emails"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.text").value("Tu código es 123456"))
                .andRespond(withSuccess("{\"id\":\"email_456\"}", MediaType.APPLICATION_JSON));

        String id = service.sendText("persona@ejemplo.com", "Código", "Tu código es 123456");

        assertEquals("email_456", id);
        server.verify();
    }

    @Test
    void respuestaDeErrorDeResendSeTraduceA503() {
        server.expect(requestTo("https://api.resend.com/emails"))
                .andRespond(withBadRequest().body("{\"message\":\"Invalid API key\"}"));

        ApiException error = assertThrows(ApiException.class,
                () -> service.sendText("persona@ejemplo.com", "Asunto", "Texto"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
        server.verify();
    }

    @Test
    void sinApiKeyNoIntentaEnviar() {
        ReflectionTestUtils.setField(service, "apiKey", "");

        ApiException error = assertThrows(ApiException.class,
                () -> service.sendText("persona@ejemplo.com", "Asunto", "Texto"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
        server.verify();
    }

    @Test
    void correoDeshabilitadoNoIntentaEnviar() {
        ReflectionTestUtils.setField(service, "correoHabilitado", false);

        ApiException error = assertThrows(ApiException.class,
                () -> service.sendText("persona@ejemplo.com", "Asunto", "Texto"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
        server.verify();
    }
}
