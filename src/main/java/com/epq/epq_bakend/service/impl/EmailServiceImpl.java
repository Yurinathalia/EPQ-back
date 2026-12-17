package com.epq.epq_bakend.service.impl;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.epq.epq_bakend.service.EmailService;
import com.epq.epq_bakend.service.ResendMailService;

@Service
public class EmailServiceImpl implements EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailServiceImpl.class);

    private final ResendMailService resendMailService;

    public EmailServiceImpl(ResendMailService resendMailService) {
        this.resendMailService = resendMailService;
    }

    @Override
    public void enviarCodigoVerificacion(String destino, String codigo) {
        resendMailService.sendText(destino, "Código de verificación",
                "Tu código de verificación es: " + codigo
                        + "\n\nEl código vence en 10 minutos. Si no solicitaste este código, ignora este mensaje.");
        log.info("Código de verificación enviado al correo de destino.");
    }
}
