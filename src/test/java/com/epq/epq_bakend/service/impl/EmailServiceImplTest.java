package com.epq.epq_bakend.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import com.epq.epq_bakend.common.exeption.ApiException;

@ExtendWith(MockitoExtension.class)
class EmailServiceImplTest {

    @Mock
    private JavaMailSender mailSender;

    private EmailServiceImpl emailService;

    @BeforeEach
    void setUp() {
        emailService = new EmailServiceImpl(mailSender);
        ReflectionTestUtils.setField(emailService, "remitente", "cuenta@ejemplo.com");
        ReflectionTestUtils.setField(emailService, "correoHabilitado", true);
    }

    @Test
    void enviarCodigoUsaElRemitenteConfigurado() {
        emailService.enviarCodigoVerificacion("persona@ejemplo.com", "123456");

        ArgumentCaptor<SimpleMailMessage> mensaje = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(mensaje.capture());
        assertEquals("cuenta@ejemplo.com", mensaje.getValue().getFrom());
        assertEquals("persona@ejemplo.com", mensaje.getValue().getTo()[0]);
        assertEquals("Código de verificación", mensaje.getValue().getSubject());
        org.junit.jupiter.api.Assertions.assertTrue(mensaje.getValue().getText().contains("123456"));
    }

    @Test
    void errorSmtpNoSeReportaComoEnvioExitoso() {
        doThrow(new MailSendException("SMTP no disponible"))
                .when(mailSender).send(any(SimpleMailMessage.class));

        ApiException error = assertThrows(ApiException.class,
                () -> emailService.enviarCodigoVerificacion("persona@ejemplo.com", "123456"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
    }

    @Test
    void correoDeshabilitadoNoIntentaEnviar() {
        ReflectionTestUtils.setField(emailService, "correoHabilitado", false);

        ApiException error = assertThrows(ApiException.class,
                () -> emailService.enviarCodigoVerificacion("persona@ejemplo.com", "123456"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
    }
}
