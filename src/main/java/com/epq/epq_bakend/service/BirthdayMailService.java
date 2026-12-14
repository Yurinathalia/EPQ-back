package com.epq.epq_bakend.service;

import java.time.LocalDate;
import java.time.MonthDay;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.epq.epq_bakend.entity.BirthdayNotificationLog;
import com.epq.epq_bakend.entity.BirthdayTemplate;
import com.epq.epq_bakend.repository.BirthdayNotificationLogRepository;

@Service
public class BirthdayMailService {
    private final JdbcTemplate jdbc;
    private final JavaMailSender mailSender;
    private final BirthdayService birthdayService;
    private final BirthdayNotificationLogRepository logRepo;
    private final java.util.concurrent.ScheduledExecutorService scheduler = java.util.concurrent.Executors.newSingleThreadScheduledExecutor();

    @Value("${app.mail.enabled:false}") private boolean mailEnabled;
    @Value("${app.mail.from:}") private String mailFrom;
    @Value("${app.birthday.days-ahead:7}") private int daysAhead;
    @Value("${app.birthday.undo-seconds:20}") private int undoSeconds;

    public BirthdayMailService(JdbcTemplate jdbc, JavaMailSender mailSender,
            BirthdayService birthdayService, BirthdayNotificationLogRepository logRepo) {
        this.jdbc = jdbc; this.mailSender = mailSender;
        this.birthdayService = birthdayService; this.logRepo = logRepo;
    }

    public List<Map<String, Object>> upcoming(int days) {
        int window = days > 0 ? days : daysAhead;
        LocalDate today = LocalDate.now();
        LocalDate end = today.plusDays(window);
        return activeEmployeesWithBirthday().stream().filter(e -> {
            LocalDate b = asDate(e.get("birth_date"));
            if (b == null) return false;
            MonthDay md = MonthDay.from(b);
            for (LocalDate d = today; !d.isAfter(end); d = d.plusDays(1)) {
                if (MonthDay.from(d).equals(md)) { e.put("nextBirthday", d.toString()); return true; }
            }
            return false;
        }).toList();
    }

    @Transactional
    public Map<String, Object> sendTodayAuto() {
        var settings = birthdayService.getOrCreateSettings();
        if (!"AUTO".equalsIgnoreCase(settings.getSendMode())) {
            return Map.of("status", "SKIPPED", "message", "El envio automatico esta desactivado (modo MANUAL).");
        }
        if ("MANUAL".equalsIgnoreCase(settings.getSelectionMode()) && settings.getDefaultTemplateId() == null) {
            throw new IllegalArgumentException("Modo automatico activo: debes elegir una plantilla predeterminada o activar seleccion aleatoria.");
        }
        return sendToday("EMAIL_AUTO", null, false);
    }

    @Transactional
    public Map<String, Object> sendToday(String channel, Long triggeredByUserId, boolean force) {
        LocalDate today = LocalDate.now();
        List<Map<String, Object>> targets = activeEmployeesWithBirthday().stream()
                .filter(e -> sameMonthDay(asDate(e.get("birth_date")), today)).toList();

        if (targets.isEmpty()) {
            return Map.of("date", today.toString(), "total", 0, "sent", 0, "skipped", 0, "failed", 0,
                    "detail", List.of(), "message", "Hoy no hay cumpleanos.");
        }

        var settings = birthdayService.getOrCreateSettings();
        if ("MANUAL".equalsIgnoreCase(settings.getSelectionMode()) && settings.getDefaultTemplateId() == null) {
            List<BirthdayTemplate> active = birthdayService.findActiveTemplates();
            if (active.size() != 1) {
                throw new IllegalArgumentException("No hay plantilla predeterminada. Elige una plantilla predeterminada o activa la seleccion aleatoria.");
            }
        }

        int sent = 0, skipped = 0, failed = 0;
        List<Map<String, Object>> detail = new ArrayList<>();
        for (Map<String, Object> e : targets) {
            BirthdayTemplate template = null;
            try {
                template = birthdayService.pickTemplateForSend();
            } catch (Exception ex) {
                detail.add(result(((Number)e.get("id")).longValue(),
                        String.valueOf(e.getOrDefault("full_name","")), resolveEmail(e), "SKIPPED", ex.getMessage()));
                skipped++;
                continue;
            }
            Map<String, Object> r = sendOne(e, template, today.getYear(), channel, triggeredByUserId, force);
            detail.add(r);
            switch (String.valueOf(r.get("status"))) {
                case "SENT", "PENDING" -> sent++;
                case "FAILED" -> failed++;
                default -> skipped++;
            }
        }
        return Map.of("date", today.toString(), "total", targets.size(),
                "sent", sent, "skipped", skipped, "failed", failed, "detail", detail);
    }

    @Transactional
    public Map<String, Object> sendTestToEmployee(Long employeeId, Long templateId, Long userId) {
        Map<String, Object> emp = activeEmployeesWithBirthday().stream()
                .filter(e -> ((Number) e.get("id")).longValue() == employeeId)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Empleado no encontrado o no activo."));
        BirthdayTemplate template = templateId != null
                ? birthdayService.findTemplateById(templateId)
                : birthdayService.pickTemplateForSend();
        return sendOne(emp, template, LocalDate.now().getYear(), "EMAIL_MANUAL", userId, true);
    }

    @Transactional
    public Map<String, Object> sendOne(Map<String, Object> e, BirthdayTemplate template,
            int year, String channel, Long userId, boolean force) {
        Long employeeId = ((Number) e.get("id")).longValue();
        String to = resolveEmail(e);
        String name = String.valueOf(e.getOrDefault("full_name", "empleado/a"));
        String firstName = String.valueOf(e.getOrDefault("first_name", name));
        String dep = String.valueOf(e.getOrDefault("dependency_name", "EPQ"));
        String subject = "Feliz cumplea\u00f1os, " + name;
        String body = render(template, name, firstName, dep);

        if (!force && logRepo.existsByEmployeeIdAndBirthdayYearAndChannelAndStatus(employeeId, year, channel, "SENT")) {
            return result(employeeId, name, to, "SKIPPED", "Ya enviado este a\u00f1o");
        }
        if (to == null || to.isBlank()) {
            saveLog(employeeId, template, body, channel, "SKIPPED", "Sin correo", userId, year);
            return result(employeeId, name, to, "SKIPPED", "Sin correo");
        }
        if (!mailEnabled || mailFrom == null || mailFrom.isBlank()) {
            saveLog(employeeId, template, body, channel, "SKIPPED", "Correo no configurado (se guard\u00f3 el intento)", userId, year);
            return result(employeeId, name, to, "SKIPPED", "Correo no configurado");
        }
        try {
            var msg = mailSender.createMimeMessage();
            var helper = new MimeMessageHelper(msg, "UTF-8");
            helper.setFrom(mailFrom);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(htmlBody(body, template, name, firstName, dep), true);
            mailSender.send(msg);
            saveLog(employeeId, template, body, channel, "SENT", null, userId, year);
            return result(employeeId, name, to, "SENT", null);
        } catch (Exception ex) {
            saveLog(employeeId, template, body, channel, "FAILED", ex.getMessage(), userId, year);
            return result(employeeId, name, to, "FAILED", ex.getMessage());
        }
    }

    public List<BirthdayNotificationLog> history() { return logRepo.findTop100ByOrderByCreatedAtDesc(); }

    private List<Map<String, Object>> activeEmployeesWithBirthday() {
        return jdbc.queryForList("""
            SELECT e.id, e.document_number, e.first_name, e.last_name, e.second_last_name,
                   e.full_name, e.birth_date, e.personal_email, e.institutional_email, e.phone,
                   d.name AS dependency_name,
                   EXISTS(
                     SELECT 1 FROM birthday_notification_log l
                     WHERE l.employee_id = e.id
                       AND l.birthday_year = YEAR(CURDATE())
                       AND l.status = 'SENT'
                   ) AS notification_sent
            FROM employee e
            LEFT JOIN dependency d ON d.id = e.dependency_id
            WHERE e.birth_date IS NOT NULL AND e.employment_status = 'ACTIVE'
            ORDER BY MONTH(e.birth_date), DAY(e.birth_date), e.last_name, e.first_name
            """);
    }

    private String resolveEmail(Map<String, Object> e) { // regla: institucional, luego personal
        String inst = asString(e.get("institutional_email"));
        if (inst != null && !inst.isBlank()) return inst.trim();
        String per = asString(e.get("personal_email"));
        return (per != null && !per.isBlank()) ? per.trim() : null;
    }

    private String render(BirthdayTemplate t, String fullName, String firstName, String dep) {
        // Mensaje del jefe (plantilla). Si no escribio nada, no se muestra.
        String custom = (t != null && t.getMessage() != null) ? t.getMessage().trim() : "";
        if (custom.isBlank()) return "";
        return custom.replace("{{nombre}}", firstName)
                     .replace("{{nombre_completo}}", fullName)
                     .replace("{{dependencia}}", dep == null ? "EPQ" : dep);
    }

        private String defaultEpqMessage(String fullName, String firstName, String dependencyName) {
        String who = (fullName != null && !fullName.isBlank()) ? fullName : firstName;
        String dep = (dependencyName != null && !dependencyName.isBlank()) ? dependencyName : "la empresa";
        return "Desde Empresas P\u00fablicas del Quind\u00edo te deseamos un feliz cumplea\u00f1os, " + who + ". "
                + "Gracias por la labor que haces en " + dep + " todos los d\u00edas y por el esfuerzo que aportas para hacer crecer nuestra empresa.";
    }

    private String htmlBody(String bossMessage, BirthdayTemplate t, String fullName, String firstName, String dependencyName) {
        String imageUrl = (t != null && t.getImageUrl() != null && !t.getImageUrl().isBlank()) ? t.getImageUrl().trim() : "";
        String img = "";
        if (!imageUrl.isEmpty()) {
            String src = escapeAttr(imageUrl);
            img = "<div style='margin:0 0 16px 0;'>"
                    + "<img src='" + src + "' alt='Feliz cumplea&ntilde;os' width='100%' "
                    + "style='width:100%;max-width:552px;height:auto;display:block;border-radius:12px;border:1px solid #e2e8f0;' />"
                    + "</div>";
            // Si es URL normal (no data:), dejamos enlace de respaldo por si el cliente de correo bloquea la imagen.
            if (!imageUrl.startsWith("data:image")) {
                img += "<p style='margin:0 0 16px 0;font-size:12px;color:#64748b;'>Si no ves la imagen, "
                        + "<a href='" + src + "' style='color:#1e3a8a;text-decoration:underline;'>&aacute;brela aqu&iacute;</a>.</p>";
            }
        }
        String greetingName = htmlSafe(firstName == null || firstName.isBlank() ? "empleado/a" : firstName);
        String main = "<div style='padding:16px 18px;background:#eff6ff;border:1px solid #dbeafe;border-left:4px solid #1e3a8a;border-radius:12px;'>"
                + "<p style='margin:0;font-size:15px;line-height:1.7;color:#334155;white-space:pre-line;'>"
                + htmlSafe(defaultEpqMessage(fullName, firstName, dependencyName)) + "</p>"
                + "</div>";
        String boss = (bossMessage != null && !bossMessage.isBlank())
                ? "<div style='margin-top:16px;padding:16px 18px;background:#f0fdf4;border:1px solid #bbf7d0;border-radius:12px;'>"
                  + "<p style='margin:0 0 8px 0;font-size:11px;line-height:1.4;letter-spacing:1px;color:#166534;font-weight:bold;'>UN MENSAJE PARA TI</p>"
                  + "<p style='margin:0;font-size:15px;line-height:1.7;color:#14532d;white-space:pre-line;'>"
                  + htmlSafe(bossMessage) + "</p></div>"
                : "";
        String header = "<table role='presentation' width='100%' cellspacing='0' cellpadding='0' border='0'>"
                + "<tr><td style='height:6px;line-height:6px;font-size:0;background-color:#1e3a8a;'>&nbsp;</td></tr>"
                + "</table>"
                + "<table role='presentation' width='100%' cellspacing='0' cellpadding='0' border='0' style='background-color:#eff6ff;'>"
                + "<tr><td align='center' style='padding:26px 24px 24px 24px;border-radius:16px 16px 0 0;font-family:Arial,Helvetica,sans-serif;'>"
                + "<p style='margin:0 0 10px 0;font-size:11px;line-height:1.4;letter-spacing:2px;color:#1e3a8a;font-weight:bold;'>EMPRESAS P&Uacute;BLICAS DEL QUIND&Iacute;O</p>"
                + "<p style='margin:0;font-size:30px;line-height:1.2;color:#1e3a8a;font-weight:bold;'>&#161;Feliz&nbsp;cumplea&#241;os!</p>"
                + "<p style='margin:12px 0 0 0;font-size:15px;line-height:1.5;color:#475569;'>Hoy celebramos tu d&iacute;a, <strong>" + greetingName + "</strong>.</p>"
                + "</td></tr></table>"
                + "<table role='presentation' width='100%' cellspacing='0' cellpadding='0' border='0'>"
                + "<tr><td style='height:3px;line-height:3px;font-size:0;background-color:#16a34a;'>&nbsp;</td></tr>"
                + "</table>";
        String footer = "<table role='presentation' width='100%' cellspacing='0' cellpadding='0' border='0' style='margin-top:22px;'>"
                + "<tr><td style='padding-top:16px;border-top:1px solid #e2e8f0;font-family:Arial,Helvetica,sans-serif;'>"
                + "<p style='margin:0;font-size:13px;line-height:1.6;color:#475569;'>Con aprecio,<br/><strong style='color:#1e3a8a;'>Empresas P&uacute;blicas del Quind&iacute;o (EPQ)</strong></p>"
                + "<p style='margin:8px 0 0 0;font-size:11px;color:#94a3b8;'>Feliz cumplea&ntilde;os, " + greetingName + ".</p>"
                + "</td></tr></table>";
        return "<!DOCTYPE html><html lang='es'><head><meta charset='UTF-8'/>"
                + "<meta name='viewport' content='width=device-width, initial-scale=1.0'/>"
                + "</head>"
                + "<body style='margin:0;padding:0;background-color:#f1f5f9;'>"
                + "<table role='presentation' width='100%' cellspacing='0' cellpadding='0' border='0' style='background-color:#f1f5f9;'>"
                + "<tr><td align='center' style='padding:24px 12px;'>"
                + "<table role='presentation' width='600' cellspacing='0' cellpadding='0' border='0' style='width:100%;max-width:600px;background:#ffffff;border:1px solid #e2e8f0;border-radius:16px;'>"
                + "<tr><td style='border-radius:16px;overflow:hidden;'>"
                + header
                + "<table role='presentation' width='100%' cellspacing='0' cellpadding='0' border='0'><tr><td style='padding:24px;font-family:Arial,Helvetica,sans-serif;'>"
                + img
                + main
                + boss
                + footer
                + "</td></tr></table>"
                + "</td></tr></table>"
                + "</td></tr></table>"
                + "</body></html>";
    }

    public Map<String, Object> previewForEmployee(Long employeeId, Long templateId) {
        Map<String, Object> emp = findEmployee(employeeId);
        BirthdayTemplate template = templateId != null ? birthdayService.findTemplateById(templateId) : birthdayService.pickTemplateForSend();
        String name = String.valueOf(emp.getOrDefault("full_name", "empleado/a"));
        String firstName = String.valueOf(emp.getOrDefault("first_name", name));
        String dep = String.valueOf(emp.getOrDefault("dependency_name", "EPQ"));
        String boss = render(template, name, firstName, dep);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("employeeId", employeeId);
        out.put("name", name);
        out.put("email", resolveEmail(emp));
        out.put("subject", "Feliz cumplea\u00f1os, " + name);
        out.put("defaultMessage", defaultEpqMessage(name, firstName, dep));
        out.put("bossMessage", boss);
        out.put("templateId", template.getId());
        out.put("templateName", template.getName());
        out.put("imageUrl", template.getImageUrl());
        out.put("html", htmlBody(boss, template, name, firstName, dep));
        return out;
    }

    private Map<String, Object> findEmployee(Long employeeId) {
        return activeEmployeesWithBirthday().stream()
                .filter(e -> ((Number) e.get("id")).longValue() == employeeId)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Empleado no encontrado o no activo."));
    }

    @Transactional
    public Map<String, Object> queueManualSend(Long employeeId, Long templateId, Long userId) {
        var settings = birthdayService.getOrCreateSettings();
        if ("AUTO".equalsIgnoreCase(settings.getSendMode())) {
            throw new IllegalArgumentException("El env\u00edo est\u00e1 en modo autom\u00e1tico. No se puede enviar manualmente.");
        }
        Map<String, Object> emp = findEmployee(employeeId);
        BirthdayTemplate template = templateId != null ? birthdayService.findTemplateById(templateId) : birthdayService.pickTemplateForSend();
        Long empId = ((Number) emp.get("id")).longValue();
        int year = LocalDate.now().getYear();
        if (logRepo.existsByEmployeeIdAndBirthdayYearAndStatus(empId, year, "SENT")
                || logRepo.existsByEmployeeIdAndBirthdayYearAndStatus(empId, year, "PENDING")) {
            throw new IllegalArgumentException("La felicitaci\u00f3n de este empleado ya fue enviada o est\u00e1 en proceso.");
        }
        String to = resolveEmail(emp);
        String name = String.valueOf(emp.getOrDefault("full_name", "empleado/a"));
        String firstName = String.valueOf(emp.getOrDefault("first_name", name));
        String dep = String.valueOf(emp.getOrDefault("dependency_name", "EPQ"));
        String boss = render(template, name, firstName, dep);
        String subject = "Feliz cumplea\u00f1os, " + name;

        if (to == null || to.isBlank()) {
            saveLog(empId, template, boss, "EMAIL_MANUAL", "SKIPPED", "Sin correo", userId, LocalDate.now().getYear());
            return result(empId, name, to, "SKIPPED", "Sin correo");
        }
        if (!mailEnabled || mailFrom == null || mailFrom.isBlank()) {
            saveLog(empId, template, boss, "EMAIL_MANUAL", "SKIPPED", "Correo no configurado (se guardo el intento)", userId, LocalDate.now().getYear());
            return result(empId, name, to, "SKIPPED", "Correo no configurado");
        }

        BirthdayNotificationLog log = new BirthdayNotificationLog();
        log.setEmployeeId(empId);
        log.setTemplateId(template.getId());
        log.setMessageText(boss == null ? "" : boss);
        log.setChannel("EMAIL_MANUAL");
        log.setStatus("PENDING");
        log.setErrorMessage(null);
        log.setSentByUserId(userId);
        log.setBirthdayYear(LocalDate.now().getYear());
        BirthdayNotificationLog saved = logRepo.save(log);

        final Long logId = saved.getId();
        final String finalTo = to;
        final String finalSubject = subject;
        final String finalHtml = htmlBody(boss, template, name, firstName, dep);
        scheduler.schedule(() -> {
            try { deliverPending(logId, finalTo, finalSubject, finalHtml); }
            catch (Exception ignored) { }
        }, undoSeconds, java.util.concurrent.TimeUnit.SECONDS);

        Map<String, Object> r = result(empId, name, to, "PENDING", "Se enviara en " + undoSeconds + " segundos. Puedes deshacer antes de ese tiempo.");
        r.put("logId", logId);
        r.put("undoSeconds", undoSeconds);
        return r;
    }

    @Transactional
    public void deliverPending(Long logId, String to, String subject, String html) {
        BirthdayNotificationLog log = logRepo.findById(logId).orElse(null);
        if (log == null) return;
        if (!"PENDING".equals(log.getStatus())) return; // cancelado o ya enviado
        try {
            var msg = mailSender.createMimeMessage();
            boolean hasInlineImage = html != null && html.contains("src='data:image");
            var helper = new MimeMessageHelper(msg, hasInlineImage, "UTF-8");
            helper.setFrom(mailFrom);
            helper.setTo(to);
            helper.setSubject(subject);

            String finalHtml = html == null ? "" : html;
            if (hasInlineImage) {
                // Gmail no renderiza data: URLs; se convierte a adjunto inline (CID).
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("src='(data:image/([a-zA-Z0-9.+-]+);base64,([^']+))'").matcher(finalHtml);
                if (m.find()) {
                    String dataUrl = m.group(1);
                    String subtype = m.group(2);
                    String base64 = m.group(3);
                    byte[] bytes = java.util.Base64.getDecoder().decode(base64);
                    finalHtml = finalHtml.replace(dataUrl, "cid:birthdayImage");
                    helper.setText(finalHtml, true);
                    helper.addInline("birthdayImage", new org.springframework.core.io.ByteArrayResource(bytes), "image/" + subtype);
                } else {
                    helper.setText(finalHtml, true);
                }
            } else {
                helper.setText(finalHtml, true);
            }

            mailSender.send(msg);
            log.setStatus("SENT");
            log.setErrorMessage(null);
            logRepo.save(log);
        } catch (Exception ex) {
            log.setStatus("FAILED");
            log.setErrorMessage(ex.getMessage());
            logRepo.save(log);
        }
    }

    @Transactional
    public Map<String, Object> cancelPending(Long logId) {
        BirthdayNotificationLog log = logRepo.findById(logId)
                .orElseThrow(() -> new IllegalArgumentException("No existe el registro."));
        if (!"PENDING".equals(log.getStatus())) {
            return Map.of("status", log.getStatus(), "cancelled", false,
                    "message", "No se puede deshacer: el mensaje ya fue " + log.getStatus().toLowerCase() + ".");
        }
        log.setStatus("CANCELLED");
        log.setErrorMessage("Cancelado por el usuario antes del envio.");
        logRepo.save(log);
        return Map.of("status", "CANCELLED", "cancelled", true, "message", "Envio cancelado.");
    }

    private void saveLog(Long employeeId, BirthdayTemplate t, String body, String channel,
            String status, String error, Long userId, int year) {
        BirthdayNotificationLog log = new BirthdayNotificationLog();
        log.setEmployeeId(employeeId);
        log.setTemplateId(t != null ? t.getId() : null);
        log.setMessageText(body);
        log.setChannel(channel);
        log.setStatus(status);
        log.setErrorMessage(error);
        log.setSentByUserId(userId);
        log.setBirthdayYear(year);
        logRepo.save(log);
    }

    private Map<String, Object> result(Long id, String name, String email, String status, String reason) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("employeeId", id); m.put("name", name); m.put("email", email);
        m.put("status", status); m.put("reason", reason); return m;
    }
    private boolean sameMonthDay(LocalDate a, LocalDate b) {
        return a != null && b != null && MonthDay.from(a).equals(MonthDay.from(b));
    }
    private LocalDate asDate(Object v) {
        if (v instanceof LocalDate d) return d;
        if (v instanceof java.sql.Date d) return d.toLocalDate();
        return v == null ? null : LocalDate.parse(v.toString().substring(0, 10));
    }
    private String asString(Object v) { return v == null ? null : String.valueOf(v); }
    private String escape(String s) { return s == null ? "" : s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;"); }
    private String escapeAttr(String s) { return escape(s).replace("\"","&quot;").replace("'","&#39;"); }

    private String htmlSafe(String s) {
        return escape(s)
            .replace("\u00e1","&aacute;").replace("\u00e9","&eacute;").replace("\u00ed","&iacute;")
            .replace("\u00f3","&oacute;").replace("\u00fa","&uacute;").replace("\u00f1","&ntilde;")
            .replace("\u00c1","&Aacute;").replace("\u00c9","&Eacute;").replace("\u00cd","&Iacute;")
            .replace("\u00d3","&Oacute;").replace("\u00da","&Uacute;").replace("\u00d1","&Ntilde;")
            .replace("\u00fc","&uuml;").replace("\u00dc","&Uuml;")
            .replace("\u00a1","&iexcl;").replace("\u00bf","&iquest;");
    }
}
