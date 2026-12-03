package com.epq.epq_bakend.service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.epq.epq_bakend.dto.NotificationDto;
import com.epq.epq_bakend.entity.Activity;
import com.epq.epq_bakend.entity.EmployeeAbsence;
import com.epq.epq_bakend.entity.NotificationState;
import com.epq.epq_bakend.repository.ActivityRepository;
import com.epq.epq_bakend.repository.EmployeeAbsenceRepository;
import com.epq.epq_bakend.repository.NotificationStateRepository;

/**
 * Fuente unica de verdad del panel de notificaciones.
 *
 * Las notificaciones se derivan en vivo de activity, employee_absence y de los
 * cumpleanos del mes; aqui se les aplica:
 *   - el vencimiento automatico (TTL configurable, 15 dias por defecto),
 *   - el estado por usuario (leida / descartada) guardado en notification_state,
 *   - los limites de cantidad que ya tenia el panel (3 por tipo, 10 en total).
 */
@Service
@Transactional(readOnly = true)
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private static final DateTimeFormatter FORMATO_FECHA = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private static final Map<String, String> NOMBRES_AUSENCIA = Map.of(
            "ABSENCE", "Ausencia",
            "PERMISSION", "Permiso",
            "SICK_LEAVE", "Incapacidad",
            "VACATION", "Vacacion",
            "LICENSE", "Licencia",
            "COMMISSION", "Comision",
            "OTHER", "Otro");

    private final ActivityRepository activityRepository;
    private final EmployeeAbsenceRepository absenceRepository;
    private final BirthdayService birthdayService;
    private final NotificationStateRepository stateRepository;

    private final int ttlDias;
    private final int maxPorTipo;
    private final int maxTotal;
    private final int retencionDias;

    public NotificationService(
            ActivityRepository activityRepository,
            EmployeeAbsenceRepository absenceRepository,
            BirthdayService birthdayService,
            NotificationStateRepository stateRepository,
            @Value("${app.notifications.ttl-days:15}") int ttlDias,
            @Value("${app.notifications.max-per-kind:3}") int maxPorTipo,
            @Value("${app.notifications.max-total:10}") int maxTotal,
            @Value("${app.notifications.retention-days:90}") int retencionDias) {
        this.activityRepository = activityRepository;
        this.absenceRepository = absenceRepository;
        this.birthdayService = birthdayService;
        this.stateRepository = stateRepository;
        this.ttlDias = ttlDias;
        this.maxPorTipo = maxPorTipo;
        this.maxTotal = maxTotal;
        this.retencionDias = retencionDias;
    }

    /** Notificaciones vigentes y no descartadas del usuario, ya ordenadas y recortadas. */
    public List<NotificationDto> listar(Long userId) {
        LocalDateTime ahora = LocalDateTime.now();
        Map<String, NotificationState> estados = estadosPorClave(userId);

        List<NotificationDto> todas = candidatas(ahora).stream()
                .filter(n -> visible(n, estados, ahora))
                .toList();

        List<NotificationDto> resultado = recortarPorTipo(todas).stream()
                .sorted(Comparator.comparing(NotificationDto::date).reversed())
                .map(n -> conEstado(n, estados))
                .toList();

        if (resultado.size() > maxTotal) {
            return List.copyOf(resultado.subList(0, maxTotal));
        }
        return List.copyOf(resultado);
    }

    @Transactional
    public List<NotificationDto> marcarLeida(Long userId, String clave) {
        String key = requerirClave(clave);
        NotificationState estado = obtenerOCrear(userId, key);
        if (estado.getReadAt() == null) {
            estado.setReadAt(LocalDateTime.now());
            stateRepository.save(estado);
        }
        return listar(userId);
    }

    @Transactional
    public List<NotificationDto> marcarTodasLeidas(Long userId) {
        List<NotificationDto> visibles = listar(userId);
        Map<String, NotificationState> estados = estadosPorClave(userId);
        LocalDateTime ahora = LocalDateTime.now();

        for (NotificationDto notificacion : visibles) {
            if (notificacion.read()) {
                continue;
            }
            NotificationState estado = estados.get(notificacion.id());
            if (estado == null) {
                estado = new NotificationState(userId, notificacion.id());
                estados.put(notificacion.id(), estado);
            }
            estado.setReadAt(ahora);
            stateRepository.save(estado);
        }
        return listar(userId);
    }

    @Transactional
    public List<NotificationDto> descartar(Long userId, String clave) {
        String key = requerirClave(clave);
        NotificationState estado = obtenerOCrear(userId, key);
        LocalDateTime ahora = LocalDateTime.now();
        estado.setDismissedAt(ahora);
        if (estado.getReadAt() == null) {
            estado.setReadAt(ahora);
        }
        stateRepository.save(estado);
        return listar(userId);
    }

    /**
     * Descarta de una vez todas las notificaciones pendientes del usuario.
     *
     * No se limita a las visibles en el panel: tambien descarta las que quedaban
     * fuera de los topes de 3 por tipo / 10 en total. De otro modo, al borrar
     * aparecerian de golpe las que estaban ocultas y pareceria que no se borro
     * nada. Las notificaciones nuevas que lleguen despues si se mostraran.
     */
    @Transactional
    public List<NotificationDto> descartarTodas(Long userId) {
        Map<String, NotificationState> estados = estadosPorClave(userId);
        LocalDateTime ahora = LocalDateTime.now();

        for (NotificationDto notificacion : candidatas(ahora)) {
            if (!visible(notificacion, estados, ahora)) {
                continue;
            }
            NotificationState estado = estados.get(notificacion.id());
            if (estado == null) {
                estado = new NotificationState(userId, notificacion.id());
                estados.put(notificacion.id(), estado);
            }
            estado.setDismissedAt(ahora);
            if (estado.getReadAt() == null) {
                estado.setReadAt(ahora);
            }
            stateRepository.save(estado);
        }
        return listar(userId);
    }

    /**
     * Limpieza diaria de estados viejos. Se conservan mas dias que el TTL, para
     * que una notificacion descartada no reaparezca antes de vencer.
     */
    @Scheduled(cron = "${app.notifications.purge-cron:0 30 3 * * *}")
    @Transactional
    public void purgarEstadosAntiguos() {
        int borrados = stateRepository.deleteEstadosAnteriores(
                LocalDateTime.now().minusDays(retencionDias));
        if (borrados > 0) {
            log.info("notification_state: eliminados {} estados con mas de {} dias",
                    borrados, retencionDias);
        }
    }

    // ------------------------------------------------------------------
    // Fuentes
    // ------------------------------------------------------------------

    /** Todas las notificaciones derivadas de las fuentes, sin filtrar ni recortar. */
    private List<NotificationDto> candidatas(LocalDateTime ahora) {
        List<NotificationDto> todas = new ArrayList<>();
        todas.addAll(actividades(ahora));
        todas.addAll(ausencias(ahora));
        todas.addAll(cumpleanos(ahora));
        return todas;
    }

    /** Aplica el tope de cantidad por tipo y devuelve las mas recientes de cada uno. */
    private List<NotificationDto> recortarPorTipo(List<NotificationDto> todas) {
        Map<String, List<NotificationDto>> porTipo = new LinkedHashMap<>();
        for (NotificationDto notificacion : todas) {
            porTipo.computeIfAbsent(notificacion.kind(), tipo -> new ArrayList<>())
                    .add(notificacion);
        }

        List<NotificationDto> resultado = new ArrayList<>();
        for (List<NotificationDto> grupo : porTipo.values()) {
            grupo.sort(Comparator.comparing(NotificationDto::date).reversed());
            resultado.addAll(grupo.subList(0, Math.min(maxPorTipo, grupo.size())));
        }
        return resultado;
    }

    private List<NotificationDto> actividades(LocalDateTime ahora) {
        return activityRepository.findAll().stream()
                .filter(a -> a.getId() != null)
                .map(a -> desdeActividad(a, ahora))
                .toList();
    }

    private List<NotificationDto> ausencias(LocalDateTime ahora) {
        return absenceRepository.findAll().stream()
                .filter(a -> a.getId() != null)
                .map(a -> desdeAusencia(a, ahora))
                .toList();
    }

    private List<NotificationDto> cumpleanos(LocalDateTime ahora) {
        LocalDate hoy = LocalDate.now();
        LocalDateTime vence = hoy.withDayOfMonth(hoy.lengthOfMonth()).atTime(23, 59, 59);

        List<NotificationDto> resultado = new ArrayList<>();
        for (Map<String, Object> fila : birthdayService.findBirthdaysByMonth(hoy.getMonthValue())) {
            Long empleadoId = numero(fila.get("id"));
            LocalDate nacimiento = fecha(fila.get("birth_date"));
            if (empleadoId == null || nacimiento == null) {
                continue;
            }

            LocalDate cumple;
            try {
                cumple = nacimiento.withYear(hoy.getYear());
            } catch (java.time.DateTimeException ex) {
                // 29 de febrero en un ano no bisiesto: se celebra el 28.
                cumple = LocalDate.of(hoy.getYear(), 2, 28);
            }
            String nombre = texto(fila.get("full_name"));
            if (nombre.isBlank()) {
                nombre = (texto(fila.get("first_name")) + " " + texto(fila.get("last_name"))).trim();
            }
            String dependencia = texto(fila.get("dependency_name"));

            String key = "birthday-" + hoy.getYear() + "-" + hoy.getMonthValue() + "-" + empleadoId;
            NotificationDto dto = new NotificationDto(
                    key,
                    "BIRTHDAY",
                    "Cumpleanos de " + (nombre.isBlank() ? "empleado" : nombre),
                    dependencia.isBlank() ? "Cumpleanos de este mes" : "Dependencia: " + dependencia,
                    formatear(cumple.atStartOfDay()),
                    formatear(vence),
                    "\uD83C\uDF82",
                    "/birthdays",
                    null,
                    false);
            resultado.add(dto);
        }

        return resultado;
    }

    private NotificationDto desdeActividad(Activity actividad, LocalDateTime ahora) {
        LocalDateTime mostrada = actividad.getCreatedAt() != null
                ? actividad.getCreatedAt()
                : actividad.getStartAt();
        if (mostrada == null) {
            mostrada = ahora;
        }

        LocalDateTime baseVencimiento = mayor(actividad.getStartAt(), actividad.getCreatedAt());
        if (baseVencimiento == null) {
            baseVencimiento = ahora;
        }

        String detalle = actividad.getLocation() == null ? "" : actividad.getLocation().trim();

        return new NotificationDto(
                "activity-" + actividad.getId(),
                "ACTIVITY",
                "Actividad: " + (actividad.getTitle() == null ? "Sin titulo" : actividad.getTitle()),
                detalle,
                formatear(mostrada),
                formatear(baseVencimiento.plusDays(ttlDias)),
                "\uD83D\uDCC5",
                "/activities",
                actividad.getStatus(),
                false);
    }

    private NotificationDto desdeAusencia(EmployeeAbsence ausencia, LocalDateTime ahora) {
        LocalDateTime mostrada = ausencia.getRegisteredAt();
        if (mostrada == null && ausencia.getStartDate() != null) {
            mostrada = ausencia.getStartDate().atStartOfDay();
        }
        if (mostrada == null) {
            mostrada = ahora;
        }

        LocalDateTime fin = ausencia.getEndDate() == null
                ? null
                : ausencia.getEndDate().atTime(23, 59, 59);
        LocalDateTime baseVencimiento = mayor(fin, ausencia.getRegisteredAt());
        if (baseVencimiento == null) {
            baseVencimiento = ahora;
        }

        String tipo = NOMBRES_AUSENCIA.getOrDefault(ausencia.getAbsenceType(), ausencia.getAbsenceType());
        String detalle = "Empleado #" + ausencia.getEmployeeId();

        return new NotificationDto(
                "absence-" + ausencia.getId(),
                "ABSENCE",
                "Ausencia: " + tipo,
                detalle,
                formatear(mostrada),
                formatear(baseVencimiento.plusDays(ttlDias)),
                "\uD83D\uDCCB",
                "/absences",
                ausencia.getStatus(),
                false);
    }

    // ------------------------------------------------------------------
    // Estado por usuario
    // ------------------------------------------------------------------

    private boolean visible(NotificationDto dto, Map<String, NotificationState> estados, LocalDateTime ahora) {
        NotificationState estado = estados.get(dto.id());
        if (estado != null && estado.getDismissedAt() != null) {
            return false;
        }
        return vigente(dto, ahora);
    }

    /** Una notificacion sigue vigente mientras no haya pasado su fecha de vencimiento. */
    private boolean vigente(NotificationDto dto, LocalDateTime ahora) {
        LocalDateTime vence = LocalDateTime.parse(dto.expiresAt(), FORMATO_FECHA);
        return !vence.isBefore(ahora);
    }

    private boolean estaLeida(NotificationDto dto, Map<String, NotificationState> estados) {
        NotificationState estado = estados.get(dto.id());
        return estado != null && estado.getReadAt() != null;
    }

    private Map<String, NotificationState> estadosPorClave(Long userId) {
        Map<String, NotificationState> estados = new HashMap<>();
        for (NotificationState estado : stateRepository.findByUserId(userId)) {
            estados.put(estado.getNotificationKey(), estado);
        }
        return estados;
    }

    private NotificationState obtenerOCrear(Long userId, String key) {
        return stateRepository.findByUserIdAndNotificationKey(userId, key)
                .orElseGet(() -> new NotificationState(userId, key));
    }

    // ------------------------------------------------------------------
    // Utilidades
    // ------------------------------------------------------------------

    /**
     * Aplica el estado de lectura y descarta lo vencido. Se centraliza aqui
     * (despues de construir el DTO) para no repetirlo en cada fuente.
     */
    private NotificationDto conEstado(NotificationDto dto, Map<String, NotificationState> estados) {
        return new NotificationDto(
                dto.id(), dto.kind(), dto.title(), dto.detail(), dto.date(),
                dto.expiresAt(), dto.icon(), dto.href(), dto.status(),
                estaLeida(dto, estados));
    }

    private static String requerirClave(String clave) {
        if (clave == null || clave.isBlank()) {
            throw new IllegalArgumentException("La clave de la notificacion es obligatoria.");
        }
        if (clave.length() > 190) {
            throw new IllegalArgumentException("La clave de la notificacion es demasiado larga.");
        }
        return clave.trim();
    }

    private static String formatear(LocalDateTime fecha) {
        return FORMATO_FECHA.format(fecha);
    }

    private static LocalDateTime mayor(LocalDateTime a, LocalDateTime b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.isAfter(b) ? a : b;
    }

    private static Long numero(Object valor) {
        if (valor instanceof Number numero) {
            return numero.longValue();
        }
        if (valor == null) {
            return null;
        }
        try {
            return Long.valueOf(valor.toString());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static LocalDate fecha(Object valor) {
        if (valor instanceof LocalDate fecha) {
            return fecha;
        }
        if (valor instanceof java.sql.Date fecha) {
            return fecha.toLocalDate();
        }
        if (valor instanceof LocalDateTime fecha) {
            return fecha.toLocalDate();
        }
        if (valor instanceof java.util.Date fecha) {
            return new java.sql.Date(fecha.getTime()).toLocalDate();
        }
        if (valor == null) {
            return null;
        }
        String texto = valor.toString();
        try {
            return LocalDate.parse(texto.length() > 10 ? texto.substring(0, 10) : texto);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static String texto(Object valor) {
        return valor == null ? "" : valor.toString().trim();
    }
}
