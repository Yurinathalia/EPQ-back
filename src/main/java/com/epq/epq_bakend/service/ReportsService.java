package com.epq.epq_bakend.service;

import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class ReportsService {

    private final JdbcTemplate jdbcTemplate;

    public ReportsService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    // ==============================
    // INFORME DE EMPLEADOS
    // ==============================

    public List<Map<String, Object>> obtenerEmpleados() {

        String sql = """
                SELECT
                    id,
                    nombre,
                    apellido,
                    documento,
                    email
                FROM empleados
                ORDER BY id
                """;

        return jdbcTemplate.queryForList(sql);
    }

    // ==============================
    // INFORME DE DEPENDENCIAS
    // ==============================

    public List<Map<String, Object>> obtenerDependencias() {

        String sql = """
                SELECT
                    id,
                    nombre
                FROM dependencias
                ORDER BY nombre
                """;

        return jdbcTemplate.queryForList(sql);
    }

    // ==============================
    // INFORME DE ACTIVIDADES
    // ==============================

    public List<Map<String, Object>> obtenerActividades() {

        String sql = """
                SELECT
                    id,
                    title AS nombre,
                    description AS descripcion,
                    start_at AS fecha,
                    end_at AS fechaFin,
                    status AS estado,
                    dependency_id AS dependenciaId,
                    activity_type AS tipo
                FROM activity
                ORDER BY start_at DESC
                """;

        return jdbcTemplate.queryForList(sql);
    }

    // ==============================
    // INFORME DE AUSENCIAS
    // ==============================

    public List<Map<String, Object>> obtenerAusencias() {

        String sql = """
                SELECT
                    id,
                    employee_id AS empleadoId,
                    absence_type AS tipo,
                    start_date AS fechaInicio,
                    end_date AS fechaFin,
                    days_count AS cantidadDias,
                    status AS estado
                FROM employee_absence
                ORDER BY start_date DESC
                """;

        return jdbcTemplate.queryForList(sql);
    }

}