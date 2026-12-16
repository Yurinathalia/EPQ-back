package com.epq.epq_bakend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.epq.epq_bakend.common.exeption.ApiException;
import com.epq.epq_bakend.dto.LoginRequest;
import com.epq.epq_bakend.dto.RegisterRequest;
import com.epq.epq_bakend.entity.AppUser;
import com.epq.epq_bakend.entity.VerificationCode;
import com.epq.epq_bakend.repository.AppUserRepository;
import com.epq.epq_bakend.repository.VerificationCodeRepository;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private AppUserRepository userRepository;

    @Mock
    private VerificationCodeRepository verificationCodeRepository;

    @Mock
    private JwtService jwtService;

    @Mock
    private EmailService emailService;

    private final PasswordEncoder encoder = new BCryptPasswordEncoder();

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, verificationCodeRepository, encoder, jwtService, emailService);
    }

    @Test
    void enviarCodigoGuardaHashYEnviaCodigoAlCorreo() {
        when(userRepository.existsByEmailIgnoreCase("persona@ejemplo.com")).thenReturn(false);
        when(verificationCodeRepository.findByEmailIgnoreCase("persona@ejemplo.com")).thenReturn(Optional.empty());

        authService.enviarCodigoVerificacion(" Persona@Ejemplo.com ");

        ArgumentCaptor<VerificationCode> savedCode = ArgumentCaptor.forClass(VerificationCode.class);
        verify(verificationCodeRepository).save(savedCode.capture());
        ArgumentCaptor<String> sentCode = ArgumentCaptor.forClass(String.class);
        verify(emailService).enviarCodigoVerificacion(eq("persona@ejemplo.com"), sentCode.capture());

        assertTrue(encoder.matches(sentCode.getValue(), savedCode.getValue().getCodeHash()));
        assertEquals(6, sentCode.getValue().length());
        assertTrue(savedCode.getValue().getExpiresAt().isAfter(LocalDateTime.now()));
        assertEquals(0, savedCode.getValue().getFailedAttempts());
    }

    @Test
    void enviarCodigoRechazaCorreoRegistrado() {
        when(userRepository.existsByEmailIgnoreCase("persona@ejemplo.com")).thenReturn(true);

        ApiException error = assertThrows(ApiException.class,
                () -> authService.enviarCodigoVerificacion(" Persona@Ejemplo.com "));

        assertEquals(HttpStatus.CONFLICT, error.getStatus());
        assertEquals("Ese correo ya está registrado.", error.getMessage());
        verifyNoInteractions(verificationCodeRepository);
        verifyNoInteractions(emailService);
    }

    @Test
    void verificarCodigoInvalidoIncrementaIntentos() {
        VerificationCode storedCode = createCode("persona@ejemplo.com", "123456", 0);
        when(verificationCodeRepository.findByEmailIgnoreCase("persona@ejemplo.com"))
                .thenReturn(Optional.of(storedCode));

        assertThrows(ApiException.class, () -> authService.verificarCodigo("persona@ejemplo.com", "000000"));

        assertEquals(1, storedCode.getFailedAttempts());
        verify(verificationCodeRepository).save(storedCode);
    }

    @Test
    void verificarCodigoCorrectoMarcaCorreoComoVerificado() {
        VerificationCode storedCode = createCode("persona@ejemplo.com", "123456", 0);
        when(verificationCodeRepository.findByEmailIgnoreCase("persona@ejemplo.com"))
                .thenReturn(Optional.of(storedCode));

        authService.verificarCodigo("persona@ejemplo.com", "123456");

        assertNotNull(storedCode.getVerifiedAt());
        verify(verificationCodeRepository).save(storedCode);
    }

    @Test
    void registerRechazaCorreoNoVerificado() {
        when(userRepository.findByUsernameIgnoreCaseOrEmailIgnoreCase("persona", "persona@ejemplo.com"))
                .thenReturn(Optional.empty());
        when(verificationCodeRepository.findByEmailIgnoreCase("persona@ejemplo.com")).thenReturn(Optional.empty());

        assertThrows(ApiException.class, () -> authService.register(
                new RegisterRequest("persona", "persona@ejemplo.com", "clave-segura")));

        verify(userRepository, never()).save(any(AppUser.class));
    }

    @Test
    void registerCreaCuentaVerificadaYConsumeElCodigo() {
        VerificationCode storedCode = createCode("persona@ejemplo.com", "123456", 0);
        storedCode.setVerifiedAt(LocalDateTime.now());
        when(userRepository.findByUsernameIgnoreCaseOrEmailIgnoreCase("persona", "persona@ejemplo.com"))
                .thenReturn(Optional.empty());
        when(verificationCodeRepository.findByEmailIgnoreCase("persona@ejemplo.com"))
                .thenReturn(Optional.of(storedCode));

        authService.register(new RegisterRequest("persona", "persona@ejemplo.com", "clave-segura"));

        ArgumentCaptor<AppUser> savedUser = ArgumentCaptor.forClass(AppUser.class);
        verify(userRepository).save(savedUser.capture());
        verify(verificationCodeRepository).delete(storedCode);
        assertEquals("persona", savedUser.getValue().getUsername());
        assertEquals("persona@ejemplo.com", savedUser.getValue().getEmail());
        assertTrue(encoder.matches("clave-segura", savedUser.getValue().getPasswordHash()));
        assertFalse(savedUser.getValue().isMustChangePassword());
    }

    @Test
    void loginFallidoNoEnviaCodigoDeVerificacion() {
        when(userRepository.findByUsernameIgnoreCaseOrEmailIgnoreCase("persona", "persona"))
                .thenReturn(Optional.empty());

        assertThrows(ApiException.class, () -> authService.login(new LoginRequest("persona", "clave")));

        verifyNoInteractions(emailService);
    }

    private VerificationCode createCode(String email, String code, int failedAttempts) {
        VerificationCode verificationCode = new VerificationCode();
        verificationCode.setEmail(email);
        verificationCode.setCodeHash(encoder.encode(code));
        verificationCode.setExpiresAt(LocalDateTime.now().plusMinutes(10));
        verificationCode.setLastSentAt(LocalDateTime.now());
        verificationCode.setFailedAttempts(failedAttempts);
        return verificationCode;
    }
}
