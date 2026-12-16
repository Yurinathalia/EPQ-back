package com.epq.epq_bakend.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;

import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import com.epq.epq_bakend.dto.LoginRequest;
import com.epq.epq_bakend.dto.LoginResponse;
import com.epq.epq_bakend.dto.RegisterRequest;
import com.epq.epq_bakend.dto.RegisterResponse;
import com.epq.epq_bakend.service.AuthService;

@RestController
@RequestMapping("/api/v1/auth")
@Validated
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/register")
    public RegisterResponse register(@Valid @RequestBody RegisterRequest request) {
        return authService.register(request);
    }

    @PostMapping("/verificar")
    public ResponseEntity<String> verificar(
            @RequestParam("correo") String correo,
            @RequestParam("codigo") String codigo) {

        authService.verificarCodigo(correo, codigo);

        return ResponseEntity.ok("Cuenta verificada exitosamente.");
    }

    @PostMapping("/enviar-codigo")
    public ResponseEntity<String> enviarCodigo(
            @RequestParam(value = "email", required = false) @Email String email,
            @RequestParam(value = "correo", required = false) @Email String correo) {

        String destino = email != null && !email.isBlank() ? email : correo;
        if (destino == null || destino.isBlank()) {
            throw new com.epq.epq_bakend.common.exeption.ApiException(
                    org.springframework.http.HttpStatus.BAD_REQUEST,
                    "El correo electrónico es obligatorio.");
        }
        authService.enviarCodigoVerificacion(destino);

        return ResponseEntity.ok("Código enviado exitosamente. Revisa tu correo.");
    }
}