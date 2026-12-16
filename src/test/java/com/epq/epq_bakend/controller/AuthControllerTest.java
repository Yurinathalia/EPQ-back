package com.epq.epq_bakend.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import com.epq.epq_bakend.service.AuthService;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    @Mock
    private AuthService authService;

    @Test
    void enviarCodigoDevuelveMensajeDeExito() {
        AuthController controller = new AuthController(authService);

        ResponseEntity<String> response = controller.enviarCodigo("persona@ejemplo.com", null);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals("Código enviado exitosamente. Revisa tu correo.", response.getBody());
        verify(authService).enviarCodigoVerificacion("persona@ejemplo.com");
    }
}
