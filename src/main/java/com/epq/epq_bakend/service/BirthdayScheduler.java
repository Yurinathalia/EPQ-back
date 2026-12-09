package com.epq.epq_bakend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class BirthdayScheduler {
    private static final Logger log = LoggerFactory.getLogger(BirthdayScheduler.class);
    private final BirthdayMailService mailService;

    public BirthdayScheduler(BirthdayMailService mailService) { this.mailService = mailService; }

    @Scheduled(cron = "${app.birthday.cron:0 0 8 * * *}", zone = "${app.birthday.timezone:America/Bogota}")
    public void sendDaily() {
        try {
            var result = mailService.sendTodayAuto();
            log.info("Cumpleanos diario: {}", result);
        } catch (Exception ex) {
            log.warn("Cumpleanos diario omitido: {}", ex.getMessage());
        }
    }
}