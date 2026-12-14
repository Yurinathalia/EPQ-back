package com.epq.epq_bakend.service;

public interface EmailService {

    void enviarCodigoVerificacion(String destino, String codigo);

}
