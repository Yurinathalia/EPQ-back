package com.epq.epq_bakend.service;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.epq.epq_bakend.common.exeption.ApiException;
import com.epq.epq_bakend.dto.LoginRequest;
import com.epq.epq_bakend.dto.LoginResponse;
import com.epq.epq_bakend.dto.RegisterRequest;
import com.epq.epq_bakend.dto.RegisterResponse;
import com.epq.epq_bakend.entity.AppUser;
import com.epq.epq_bakend.entity.VerificationCode;
import com.epq.epq_bakend.repository.AppUserRepository;
import com.epq.epq_bakend.repository.VerificationCodeRepository;
import org.springframework.dao.DataIntegrityViolationException;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.Set;

@Service
public class AuthService {

    private static final int MAX_INTENTOS = 5;
    private static final int MINUTOS_BLOQUEO = 15;
    private static final int MAX_INTENTOS_CODIGO = 5;
    private static final int MINUTOS_EXPIRACION_CODIGO = 10;
    private static final int SEGUNDOS_ENTRE_CODIGOS = 60;
    private static final Set<String> ROLES_PERMITIDOS = Set.of("BOSS", "MANAGER");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final AppUserRepository repository;
    private final VerificationCodeRepository verificationCodeRepository;
    private final PasswordEncoder encoder;
    private final JwtService jwtService;
    private final EmailService emailService;
    private final String hashFalso;

    public AuthService(
            AppUserRepository repository,
            VerificationCodeRepository verificationCodeRepository,
            PasswordEncoder encoder,
            JwtService jwtService,
            EmailService emailService) {

        this.repository = repository;
        this.verificationCodeRepository = verificationCodeRepository;
        this.encoder = encoder;
        this.jwtService = jwtService;
        this.emailService = emailService;

        this.hashFalso = encoder.encode("contraseña-falsa");
    }

    @Transactional
    public void enviarCodigoVerificacion(String correo) {
        String email = normalizarCorreo(correo);
        if (repository.existsByEmailIgnoreCase(email)) {
            throw new ApiException(HttpStatus.CONFLICT, "Ese correo ya está registrado.");
        }

        LocalDateTime ahora = LocalDateTime.now();
        VerificationCode verificacion = verificationCodeRepository.findByEmailIgnoreCase(email)
                .orElseGet(VerificationCode::new);

        if (verificacion.getLastSentAt() != null
                && verificacion.getLastSentAt().isAfter(ahora.minusSeconds(SEGUNDOS_ENTRE_CODIGOS))) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "Espera un minuto antes de solicitar otro código.");
        }

        String codigo = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1_000_000));
        verificacion.setEmail(email);
        verificacion.setCodeHash(encoder.encode(codigo));
        verificacion.setExpiresAt(ahora.plusMinutes(MINUTOS_EXPIRACION_CODIGO));
        verificacion.setLastSentAt(ahora);
        verificacion.setVerifiedAt(null);
        verificacion.setFailedAttempts(0);

        try {
            verificationCodeRepository.saveAndFlush(verificacion);
        } catch (DataIntegrityViolationException ex) {
            // Puede ocurrir si dos peticiones llegan al mismo tiempo para el mismo email.
            throw new ApiException(HttpStatus.CONFLICT, "Ese correo ya tiene un proceso activo. Inténtalo en un momento.");
        }

        try {
            emailService.enviarCodigoVerificacion(email, codigo);
        } catch (ApiException ex) {
            // Si el envío falla, borramos el registro para que el usuario pueda reintentar.
            verificationCodeRepository.delete(verificacion);
            throw ex;
        }
    }

    public void verificarCodigo(String correo, String codigo) {
        String email = normalizarCorreo(correo);
        VerificationCode verificacion = verificationCodeRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> codigoInvalido());
        LocalDateTime ahora = LocalDateTime.now();

        if (!verificacion.getExpiresAt().isAfter(ahora)) {
            verificationCodeRepository.delete(verificacion);
            throw codigoInvalido();
        }
        if (verificacion.getFailedAttempts() >= MAX_INTENTOS_CODIGO) {
            verificationCodeRepository.delete(verificacion);
            throw codigoInvalido();
        }
        System.out.println("Código recibido: [" + codigo + "]");
        System.out.println("Hash BD: " + verificacion.getCodeHash());
        System.out.println("Expira: " + verificacion.getExpiresAt());
        System.out.println("Ahora: " + LocalDateTime.now());
        System.out.println("Coincide: " +
                encoder.matches(codigo.trim(), verificacion.getCodeHash()));

        if (codigo == null || !codigo.matches("[0-9]{6}")
                || !encoder.matches(codigo.trim(), verificacion.getCodeHash())) {
            verificacion.setFailedAttempts(verificacion.getFailedAttempts() + 1);
            if (verificacion.getFailedAttempts() >= MAX_INTENTOS_CODIGO) {
                verificationCodeRepository.delete(verificacion);
            } else {
                verificationCodeRepository.save(verificacion);
            }
            throw codigoInvalido();
        }

        if (verificacion.getVerifiedAt() == null) {
            verificacion.setVerifiedAt(ahora);
            verificacion.setExpiresAt(ahora.plusMinutes(MINUTOS_EXPIRACION_CODIGO));
            verificationCodeRepository.save(verificacion);
        }
    }

    public LoginResponse login(LoginRequest request) {
        String identificador = request.identificador().trim();
        AppUser usuario = repository
                .findByUsernameIgnoreCaseOrEmailIgnoreCase(identificador, identificador)
                .orElse(null);

        if (usuario == null) {
            encoder.matches(request.password(), hashFalso);
            throw credencialesInvalidas();
        }

        if (usuario.getLockedUntil() != null && usuario.getLockedUntil().isAfter(LocalDateTime.now())) {
            throw new ApiException(HttpStatus.LOCKED,
                    "Cuenta bloqueada temporalmente por intentos fallidos. Inténtalo más tarde.");
        }

        if (!usuario.isActive() || !encoder.matches(request.password(), usuario.getPasswordHash())) {
            registrarFallo(usuario);
            throw credencialesInvalidas();
        }

        if (!ROLES_PERMITIDOS.contains(usuario.getRole())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "No tienes permiso para acceder a esta aplicación.");
        }

        usuario.setFailedLoginAttempts(0);
        usuario.setLockedUntil(null);
        usuario.setLastLoginAt(LocalDateTime.now());
        repository.save(usuario);

        JwtService.TokenGenerado token = jwtService.generar(usuario);
        return new LoginResponse(token.valor(), token.expiraEn(), usuario.getUsername(), usuario.getRole());
    }

    private void registrarFallo(AppUser usuario) {
        int intentos = usuario.getFailedLoginAttempts() + 1;
        if (intentos >= MAX_INTENTOS) {
            usuario.setLockedUntil(LocalDateTime.now().plusMinutes(MINUTOS_BLOQUEO));
            intentos = 0;
        }
        usuario.setFailedLoginAttempts(intentos);
        repository.save(usuario);
    }

    private ApiException credencialesInvalidas() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "Usuario o contraseña incorrectos.");
    }

    private ApiException codigoInvalido() {
        return new ApiException(HttpStatus.BAD_REQUEST, "El código no es válido o ya venció.");
    }

    private String normalizarCorreo(String correo) {
        if (correo == null || correo.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "El correo electrónico es obligatorio.");
        }
        return correo.trim().toLowerCase(Locale.ROOT);
    }

    @Transactional
    public RegisterResponse register(RegisterRequest request) {

        System.out.println("ENTRO AL SERVICE");

        String username = request.username().trim();
        String email = normalizarCorreo(request.email());

        if (repository.findByUsernameIgnoreCaseOrEmailIgnoreCase(username, email).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "El usuario o correo ya está registrado.");
        }

        VerificationCode verificacion = verificationCodeRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                        "Primero debes verificar tu correo electrónico."));
        if (verificacion.getVerifiedAt() == null
                || !verificacion.getExpiresAt().isAfter(LocalDateTime.now())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Primero debes verificar tu correo electrónico.");
        }

        AppUser usuario = new AppUser();
        usuario.setUsername(username);
        usuario.setEmail(email);
        usuario.setPasswordHash(encoder.encode(request.password()));
        usuario.setRole("MANAGER");
        usuario.setActive(true);
        usuario.setMustChangePassword(false);

        repository.save(usuario);
        verificationCodeRepository.delete(verificacion);

        return new RegisterResponse(
                usuario.getId(),
                usuario.getUsername(),
                usuario.getEmail(),
                usuario.getRole(),
                "Usuario registrado correctamente");
    }

    private String generarCodigo() {

        int numero = (int) (Math.random() * 900000) + 100000;

        return String.valueOf(numero);
    }

    public void enviarCodigo(String email) {

        String codigo = generarCodigo();

        emailService.enviarCodigoVerificacion(
                email,
                codigo);
    }

}