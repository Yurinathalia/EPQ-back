package com.epq.epq_bakend.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.epq.epq_bakend.entity.BirthdaySettings;
import com.epq.epq_bakend.entity.BirthdayTemplate;
import com.epq.epq_bakend.repository.BirthdaySettingsRepository;
import com.epq.epq_bakend.repository.BirthdayTemplateRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Random;

@Service
@Transactional(readOnly = true)
public class BirthdayService {
    private final BirthdayTemplateRepository templateRepository;
    private final BirthdaySettingsRepository settingsRepository;
    private final JdbcTemplate jdbcTemplate;
    private final Random random = new Random();

    public BirthdayService(BirthdayTemplateRepository templateRepository,
                           BirthdaySettingsRepository settingsRepository,
                           JdbcTemplate jdbcTemplate) {
        this.templateRepository = templateRepository;
        this.settingsRepository = settingsRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<BirthdayTemplate> findActiveTemplates() {
        return templateRepository.findByActiveTrueOrderByNameAsc();
    }

    public List<BirthdayTemplate> findAllTemplates() {
        return templateRepository.findAll().stream()
                .sorted((a, b) -> String.valueOf(a.getName()).compareToIgnoreCase(String.valueOf(b.getName())))
                .toList();
    }

    public BirthdayTemplate findTemplateById(Long id) {
        return templateRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("No existe la plantilla con id " + id));
    }

    @Transactional
    public BirthdayTemplate saveTemplate(BirthdayTemplate template) {
        if (template == null) throw new IllegalArgumentException("La plantilla es obligatoria.");
        if (template.getName() == null || template.getName().isBlank()) {
            throw new IllegalArgumentException("El nombre de la plantilla es obligatorio.");
        }
        if (template.getMessage() == null) template.setMessage("");
        if (template.getActive() == null) template.setActive(true);
        if (template.getIsDefault() == null) template.setIsDefault(false);
        // si se marca como predeterminada, desmarcar las dem?s
        BirthdayTemplate saved = templateRepository.save(template);
        if (Boolean.TRUE.equals(saved.getIsDefault()) && saved.getId() != null) {
            markDefault(saved.getId());
            saved.setIsDefault(true);
        }
        return saved;
    }

    @Transactional
    public void deleteTemplate(Long id) {
        BirthdayTemplate t = findTemplateById(id);
        if (Boolean.TRUE.equals(t.getIsDefault())) {
            throw new IllegalArgumentException("No puedes eliminar la plantilla predeterminada. Elige otra primero.");
        }
        BirthdaySettings s = getOrCreateSettings();
        if (id != null && id.equals(s.getDefaultTemplateId())) {
            s.setDefaultTemplateId(null);
            s.setUpdatedAt(LocalDateTime.now());
            settingsRepository.save(s);
        }
        templateRepository.delete(t);
    }

    @Transactional
    public BirthdaySettings getOrCreateSettings() {
        return settingsRepository.findById(1L).orElseGet(() -> {
            try {
                BirthdaySettings s = new BirthdaySettings();
                s.setId(1L);
                s.setSendMode("MANUAL");
                s.setSelectionMode("MANUAL");
                s.setDefaultTemplateId(null);
                s.setUpdatedAt(java.time.LocalDateTime.now());
                return settingsRepository.save(s);
            } catch (org.springframework.dao.DataIntegrityViolationException |
                     org.springframework.orm.ObjectOptimisticLockingFailureException e) {
                // Another thread already created it; just read it.
                return settingsRepository.findById(1L)
                        .orElseThrow(() -> new RuntimeException("No se pudo obtener la configuración de cumpleaños."));
            }
        });
    }

    @Transactional
    public BirthdaySettings saveSettings(BirthdaySettings incoming) {
        BirthdaySettings s = getOrCreateSettings();
        String sendMode = "AUTO".equalsIgnoreCase(incoming.getSendMode()) ? "AUTO" : "MANUAL";
        String selectionMode = "RANDOM".equalsIgnoreCase(incoming.getSelectionMode()) ? "RANDOM" : "MANUAL";
        Long defaultId = incoming.getDefaultTemplateId();

        if ("MANUAL".equals(selectionMode)) {
            if (defaultId == null) {
                // permite quitar predeterminada; si es AUTO se valida al enviar/guardar
                clearDefaults();
            } else {
                BirthdayTemplate t = findTemplateById(defaultId);
                markDefault(t.getId());
                defaultId = t.getId();
            }
        } else {
            defaultId = null;
            clearDefaults();
        }

        s.setSendMode(sendMode);
        s.setSelectionMode(selectionMode);
        s.setDefaultTemplateId(defaultId);
        s.setUpdatedAt(LocalDateTime.now());
        return settingsRepository.save(s);
    }

    @Transactional
    public void markDefault(Long templateId) {
        List<BirthdayTemplate> all = templateRepository.findAll();
        for (BirthdayTemplate t : all) {
            boolean isDef = t.getId() != null && t.getId().equals(templateId);
            if (Boolean.TRUE.equals(t.getIsDefault()) != isDef) {
                t.setIsDefault(isDef);
                templateRepository.save(t);
            }
        }
    }

    @Transactional
    public void clearDefaults() {
        for (BirthdayTemplate t : templateRepository.findAll()) {
            if (Boolean.TRUE.equals(t.getIsDefault())) {
                t.setIsDefault(false);
                templateRepository.save(t);
            }
        }
    }

    public BirthdayTemplate pickTemplateForSend() {
        BirthdaySettings s = getOrCreateSettings();
        List<BirthdayTemplate> active = findActiveTemplates();
        if (active.isEmpty()) {
            throw new IllegalArgumentException("No hay plantillas activas. Crea una plantilla primero.");
        }
        if ("RANDOM".equalsIgnoreCase(s.getSelectionMode())) {
            return active.get(random.nextInt(active.size()));
        }
        if (s.getDefaultTemplateId() != null) {
            return active.stream()
                    .filter(t -> s.getDefaultTemplateId().equals(t.getId()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("La plantilla predeterminada no está activa. Elige otra."));
        }
        // fallback: si solo hay una activa, úsala
        if (active.size() == 1) return active.get(0);
        throw new IllegalArgumentException("Debes elegir una plantilla predeterminada o activar la selección aleatoria.");
    }

    public List<Map<String, Object>> findBirthdaysByMonth(int month) {
        if (month < 1 || month > 12) throw new IllegalArgumentException("El mes debe estar entre 1 y 12.");
        return jdbcTemplate.queryForList("""
                SELECT e.id, e.document_number, e.first_name, e.last_name,
                       e.second_last_name, e.full_name, e.birth_date,
                       d.name AS dependency_name,
                       EXISTS(
                         SELECT 1 FROM birthday_notification_log l
                         WHERE l.employee_id = e.id
                           AND l.birthday_year = YEAR(CURDATE())
                           AND l.status = 'SENT'
                       ) AS notification_sent
                FROM employee e
                LEFT JOIN dependency d ON d.id = e.dependency_id
                WHERE e.birth_date IS NOT NULL
                  AND MONTH(e.birth_date) = ?
                  AND e.employment_status = 'ACTIVE'
                ORDER BY DAY(e.birth_date), e.last_name, e.first_name
                """, month);
    }
}


