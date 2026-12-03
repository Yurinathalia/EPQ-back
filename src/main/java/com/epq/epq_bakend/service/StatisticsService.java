package com.epq.epq_bakend.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.epq.epq_bakend.repository.ActivityRepository;
import com.epq.epq_bakend.repository.DependencyParentRepository;
import com.epq.epq_bakend.repository.EmployeeAbsenceRepository;

import java.util.Map;

@Service
@Transactional(readOnly = true)
public class StatisticsService {
    private final JdbcTemplate jdbcTemplate;
    private final DependencyParentRepository dependencyParentRepository;
    private final EmployeeAbsenceRepository absenceRepository;
    private final ActivityRepository activityRepository;

    public StatisticsService(JdbcTemplate jdbcTemplate,
                             DependencyParentRepository dependencyParentRepository,
                             EmployeeAbsenceRepository absenceRepository,
                             ActivityRepository activityRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.dependencyParentRepository = dependencyParentRepository;
        this.absenceRepository = absenceRepository;
        this.activityRepository = activityRepository;
    }

    public Overview getOverview() {
        Long employees = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM employee WHERE is_deleted = FALSE", Long.class);
        Long activeEmployees = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM employee WHERE is_deleted = FALSE AND employment_status = 'ACTIVE'",
                Long.class);
        return new Overview(
                employees == null ? 0 : employees,
                activeEmployees == null ? 0 : activeEmployees,
                dependencyParentRepository.countByActiveTrue(),
                contarSubdependenciasActivas(),
                absenceRepository.count(),
                activityRepository.count());
    }

    private long contarSubdependenciasActivas() {
        Long count = jdbcTemplate.queryForObject("""
                SELECT COUNT(DISTINCT d.id)
                FROM dependency d
                INNER JOIN dependency_parent p ON p.id = d.parent_id
                WHERE d.is_active = TRUE AND p.is_active = TRUE
                """, Long.class);
        return count == null ? 0 : count;
    }

    public Map<String, Object> getEmployeeCountsByDependency() {
        return jdbcTemplate.query("""
                SELECT d.id AS dependency_id, d.name AS dependency_name,
                       COUNT(e.id) AS employee_count
                FROM dependency d
                LEFT JOIN employee e ON e.dependency_id = d.id AND e.is_deleted = FALSE
                GROUP BY d.id, d.name
                ORDER BY d.name
                """, rs -> {
            java.util.LinkedHashMap<String, Object> result = new java.util.LinkedHashMap<>();
            while (rs.next()) result.put(rs.getString("dependency_name"), rs.getLong("employee_count"));
            return result;
        });
    }

    public record Overview(long employees, long activeEmployees, long dependencies,
                           long subdependencies, long absences, long activities) { }
}

