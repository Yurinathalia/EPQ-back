package com.epq.epq_bakend.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record EmailVerificationRequest(
        @NotBlank(message = "Escribe un correo electrónico")
        @Email(message = "El correo electrónico no es válido")
        @Size(max = 180, message = "El correo electrónico es demasiado largo")
        String email) {
}
