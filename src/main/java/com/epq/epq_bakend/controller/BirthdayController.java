package com.epq.epq_bakend.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import com.epq.epq_bakend.entity.BirthdayTemplate;
import com.epq.epq_bakend.repository.BirthdayNotificationLogRepository;
import com.epq.epq_bakend.service.BirthdayMailService;
import com.epq.epq_bakend.service.BirthdayService;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/birthdays")
public class BirthdayController {
    private final BirthdayService birthdayService;
    private final BirthdayMailService birthdayMailService;
    private final BirthdayNotificationLogRepository logRepo;

    public BirthdayController(BirthdayService birthdayService,
                              BirthdayMailService birthdayMailService,
                              BirthdayNotificationLogRepository logRepo) {
        this.birthdayService = birthdayService;
        this.birthdayMailService = birthdayMailService;
        this.logRepo = logRepo;
    }

    @GetMapping("/month/{month}")
    public List<Map<String, Object>> findBirthdaysByMonth(@PathVariable int month) {
        return birthdayService.findBirthdaysByMonth(month);
    }

    @GetMapping("/templates")
    public List<BirthdayTemplate> findActiveTemplates() {
        return birthdayService.findAllTemplates();
    }

    @GetMapping("/templates/{id}")
    public BirthdayTemplate findTemplateById(@PathVariable Long id) {
        return birthdayService.findTemplateById(id);
    }

    @PostMapping("/templates")
    @ResponseStatus(HttpStatus.CREATED)
    public BirthdayTemplate createTemplate(@RequestBody BirthdayTemplate template) {
        return birthdayService.saveTemplate(template);
    }

    @PutMapping("/templates/{id}")
    public BirthdayTemplate updateTemplate(@PathVariable Long id, @RequestBody BirthdayTemplate template) {
        template.setId(id);
        return birthdayService.saveTemplate(template);
    }

    @DeleteMapping("/templates/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteTemplate(@PathVariable Long id) {
        birthdayService.deleteTemplate(id);
    }

    @GetMapping("/settings")
    public com.epq.epq_bakend.entity.BirthdaySettings getSettings() {
        return birthdayService.getOrCreateSettings();
    }

    @PutMapping("/settings")
    public com.epq.epq_bakend.entity.BirthdaySettings saveSettings(@RequestBody com.epq.epq_bakend.entity.BirthdaySettings settings) {
        return birthdayService.saveSettings(settings);
    }

    @GetMapping("/upcoming")
    public List<Map<String, Object>> upcoming(@RequestParam(defaultValue = "7") int days) {
        return birthdayMailService.upcoming(days);
    }

    @PostMapping("/send-today")
    public Map<String, Object> sendToday(@RequestParam(defaultValue = "false") boolean force) {
        return birthdayMailService.sendToday("EMAIL_MANUAL", null, force);
    }

    @PostMapping("/send-test/{employeeId}")
    public Map<String, Object> sendTest(@PathVariable Long employeeId,
                                        @RequestParam(required = false) Long templateId) {
        // Envio manual con ventana corta de deshacer.
        return birthdayMailService.queueManualSend(employeeId, templateId, null);
    }

    @PostMapping("/send-now/{employeeId}")
    public Map<String, Object> sendNow(@PathVariable Long employeeId,
                                       @RequestParam(required = false) Long templateId) {
        return birthdayMailService.sendTestToEmployee(employeeId, templateId, null);
    }

    @PostMapping("/cancel/{logId}")
    public Map<String, Object> cancel(@PathVariable Long logId) {
        return birthdayMailService.cancelPending(logId);
    }

    @GetMapping("/preview/{employeeId}")
    public Map<String, Object> preview(@PathVariable Long employeeId,
                                       @RequestParam(required = false) Long templateId) {
        return birthdayMailService.previewForEmployee(employeeId, templateId);
    }

    @GetMapping("/history")
    public List<com.epq.epq_bakend.entity.BirthdayNotificationLog> history() {
        return logRepo.findTop100ByOrderByCreatedAtDesc();
    }
}

