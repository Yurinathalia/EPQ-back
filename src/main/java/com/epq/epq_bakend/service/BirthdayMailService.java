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
        String subject = "Feliz cumpleaños, " + name;
        String body = render(template, name, firstName, dep);

        if (!force && logRepo.existsByEmployeeIdAndBirthdayYearAndChannelAndStatus(employeeId, year, channel, "SENT")) {
            return result(employeeId, name, to, "SKIPPED", "Ya enviado este año");
        }
        if (to == null || to.isBlank()) {
            saveLog(employeeId, template, body, channel, "SKIPPED", "Sin correo", userId, year);
            return result(employeeId, name, to, "SKIPPED", "Sin correo");
        }
        if (!mailEnabled || mailFrom == null || mailFrom.isBlank()) {
            saveLog(employeeId, template, body, channel, "SKIPPED", "Correo no configurado (se guardó el intento)", userId, year);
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
                   d.name AS dependency_name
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
        return "Desde Empresas Públicas del Quindío te deseamos un feliz cumpleaños, " + who + ". "
                + "Gracias por la labor que haces en " + dep + " todos los días y por el esfuerzo que aportas para hacer crecer nuestra empresa.";
    }

    private String htmlBody(String bossMessage, BirthdayTemplate t, String fullName, String firstName, String dependencyName) {
        String img = (t != null && t.getImageUrl() != null && !t.getImageUrl().isBlank())
                ? "<div style='margin-bottom:16px'><img src='" + escapeAttr(t.getImageUrl()) + "' alt='Feliz cumpleaños' style='max-width:100%;border-radius:14px;display:block'/></div>"
                : "";
        String main = "<p style='font-size:17px;line-height:1.7;color:#334155;white-space:pre-line;margin:0 0 14px 0'>"
                + escape(defaultEpqMessage(fullName, firstName, dependencyName)) + "</p>";
        String boss = (bossMessage != null && !bossMessage.isBlank())
                ? "<div style='margin-top:14px;padding:14px 16px;background:#fff7ed;border:1px solid #fed7aa;border-radius:12px;'>"
                  + "<p style='margin:0;font-size:15px;line-height:1.7;color:#7c2d12;white-space:pre-line'>"
                  + escape(bossMessage) + "</p></div>"
                : "";
        return "<div style='font-family:Arial,sans-serif;max-width:640px;margin:0 auto;padding:24px;background:#ffffff'>"
                + "<div style='padding:20px;border:1px solid #fde68a;border-radius:18px;background:linear-gradient(180deg,#fffaf5,#ffffff)'>"
                + "<h2 style='margin:0 0 12px 0;color:#c2410c;font-size:26px'>¡Feliz cumpleaños!</h2>"
                + img + main + boss
                + "<p style='margin:18px 0 0 0;color:#64748b;font-size:13px'>Con aprecio,<br><strong>Empresas Públicas del Quindío (EPQ)</strong></p>"
                + "</div></div>";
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
        out.put("subject", "Feliz cumpleaños, " + name);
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
        Map<String, Object> emp = findEmployee(employeeId);
        BirthdayTemplate template = templateId != null ? birthdayService.findTemplateById(templateId) : birthdayService.pickTemplateForSend();
        Long empId = ((Number) emp.get("id")).longValue();
        String to = resolveEmail(emp);
        String name = String.valueOf(emp.getOrDefault("full_name", "empleado/a"));
        String firstName = String.valueOf(emp.getOrDefault("first_name", name));
        String dep = String.valueOf(emp.getOrDefault("dependency_name", "EPQ"));
        String boss = render(template, name, firstName, dep);
        String subject = "Feliz cumpleaños, " + name;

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
            var helper = new MimeMessageHelper(msg, "UTF-8");
            helper.setFrom(mailFrom);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(html, true);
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
}