package com.epq.epq_bakend.controller;

import com.epq.epq_bakend.service.ReportsService;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/reports")
public class ReportsController {

    private final ReportsService reportsService;

    public ReportsController(ReportsService reportsService) {
        this.reportsService = reportsService;
    }

    // ==============================
    // INFORME DE EMPLEADOS
    // ==============================

    @GetMapping("/employees")
    public ResponseEntity<List<Map<String, Object>>> empleados() {

        return ResponseEntity.ok(
            reportsService.obtenerEmpleados()
        );
    }

    // ==============================
    // INFORME DE DEPENDENCIAS
    // ==============================

    @GetMapping("/dependencies")
    public ResponseEntity<List<Map<String, Object>>> dependencias() {

        return ResponseEntity.ok(
            reportsService.obtenerDependencias()
        );
    }

    // ==============================
    // INFORME DE ACTIVIDADES
    // ==============================

    @GetMapping("/activities")
    public ResponseEntity<List<Map<String, Object>>> actividades() {

        return ResponseEntity.ok(
            reportsService.obtenerActividades()
        );
    }

    // ==============================
    // INFORME DE AUSENCIAS
    // ==============================

    @GetMapping("/absences")
    public ResponseEntity<List<Map<String, Object>>> ausencias() {

        return ResponseEntity.ok(
            reportsService.obtenerAusencias()
        );
    }

}