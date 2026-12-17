package com.epq.epq_bakend.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import com.epq.epq_bakend.common.exeption.ApiException;
import com.epq.epq_bakend.service.ResendMailService;

@ExtendWith(MockitoExtension.class)
class EmailServiceImplTest {

    @Mock
    private ResendMailService resendMailService;

    private EmailServiceImpl emailService;

    @BeforeEach
    void setUp() {
        emailService = new EmailServiceImpl(resendMailService);
    }

    @Test
    void enviarCodigoUsaElServicioDeCorreo() {
        emailService.enviarCodigoVerificacion("persona@ejemplo.com", "123456");

        verify(resendMailService).sendText(eq("persona@ejemplo.com"), eq("Código de verificación"),
                contains("123456"));
    }

    @Test
    void errorDelProveedorNoSeReportaComoEnvioExitoso() {
        doThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Resend no disponible"))
                .when(resendMailService).sendText(anyString(), anyString(), anyString());

        ApiException error = assertThrows(ApiException.class,
                () -> emailService.enviarCodigoVerificacion("persona@ejemplo.com", "123456"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
    }

    @Test
    void correoDeshabilitadoNoIntentaEnviar() {
        doThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "El servicio de correo está deshabilitado."))
                .when(resendMailService).sendText(anyString(), anyString(), anyString());

        ApiException error = assertThrows(ApiException.class,
                () -> emailService.enviarCodigoVerificacion("persona@ejemplo.com", "123456"));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.getStatus());
    }
}
