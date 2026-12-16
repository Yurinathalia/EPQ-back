package com.epq.epq_bakend.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import com.epq.epq_bakend.common.exeption.ApiException;
import com.epq.epq_bakend.service.EmailService;

@Service
public class EmailServiceImpl implements EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailServiceImpl.class);

    private final JavaMailSender mailSender;

    @Value("${app.mail.from:${spring.mail.username:}}")
    private String remitente;

    @Value("${app.mail.enabled:false}")
    private boolean correoHabilitado;

    public EmailServiceImpl(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    @Override
    public void enviarCodigoVerificacion(String destino, String codigo) {

        if (!correoHabilitado) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "El servicio de correo está deshabilitado.");
        }

        if (remitente == null || remitente.isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "El servicio de correo no está configurado.");
        }

        SimpleMailMessage mensaje = new SimpleMailMessage();

        mensaje.setFrom(remitente);
        mensaje.setTo(destino);
        mensaje.setSubject("Código de verificación");
        mensaje.setText("Tu código de verificación es: " + codigo
                + "\n\nEl código vence en 10 minutos. Si no solicitaste este código, ignora este mensaje.");

        try {
            mailSender.send(mensaje);
            log.info("Código de verificación enviado al correo de destino.");
        } catch (MailException ex) {
            log.error("No se pudo enviar el código de verificación por correo.", ex);
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "No se pudo enviar el código. Revisa la configuración del correo e inténtalo de nuevo.");
        }
    }
}
