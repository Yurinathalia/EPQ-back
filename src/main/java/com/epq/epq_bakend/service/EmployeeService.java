package com.epq.epq_bakend.service;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.epq.epq_bakend.common.exeption.ApiException;
import com.epq.epq_bakend.entity.Dependency;
import com.epq.epq_bakend.entity.Employee;
import com.epq.epq_bakend.repository.DependencyRepository;
import com.epq.epq_bakend.repository.EmployeeRepository;

@Service
public class EmployeeService {

    private static final Pattern INTERN_OR_STUDENT = Pattern.compile(
            "\\b(aprendiz(?:es)?|pasantes?|practicantes?|practicas?|estudiantes?)\\b");

    private final EmployeeRepository repository;
    private final DependencyRepository dependencyRepository;

    public EmployeeService(EmployeeRepository repository, DependencyRepository dependencyRepository) {
        this.repository = repository;
        this.dependencyRepository = dependencyRepository;
    }

    public List<Employee> listar() {
        return repository.findAll();
    }

    public List<Employee> listarPorDependencia(Long dependencyId) {
        return repository.findByDependencyIdAndDeletedFalse(dependencyId);
    }

    @Transactional
    public Employee guardar(Employee employee) {
        aplicarDependencia(employee);
        return repository.save(employee);
    }

    public void eliminar(Long id) {
        Employee employee = repository.findById(id)
                .orElseThrow(() -> new RuntimeException("Empleado no encontrado"));
        employee.setDeleted(true);
        repository.save(employee);
    }

    public Employee buscarPorDocumento(String documento) {

        return repository.findByDocumentNumber(documento)
                .orElseThrow(() -> new RuntimeException("Empleado no encontrado"));
    }

    public List<Employee> buscarPorNombre(String nombre) {
        return repository.findByFirstNameContainingIgnoreCase(nombre);
    }

    public List<Employee> buscarPorApellido(String apellido) {
        return repository.findByLastNameContainingIgnoreCase(apellido);
    }

    public List<Employee> buscarPorNombreCompleto(String nombre) {
        return repository.findByFullNameContainingIgnoreCase(nombre);
    }

    public Employee actualizar(
            Long id,
            Employee employeeActualizado) {

        Employee employee = repository.findById(id)
                .orElseThrow(() -> new RuntimeException(
                        "Empleado no encontrado"));

        employee.setDocumentType(
                employeeActualizado.getDocumentType());

        employee.setDocumentNumber(
                employeeActualizado.getDocumentNumber());

        employee.setFirstName(
                employeeActualizado.getFirstName());

        employee.setMiddleName(
                employeeActualizado.getMiddleName());

        employee.setLastName(
                employeeActualizado.getLastName());

        employee.setSecondLastName(
                employeeActualizado.getSecondLastName());

        employee.setSex(
                employeeActualizado.getSex());

        employee.setBirthDate(
                employeeActualizado.getBirthDate());

        employee.setAddress(
                employeeActualizado.getAddress());

        employee.setCity(
                employeeActualizado.getCity());

        employee.setPhone(
                employeeActualizado.getPhone());

        employee.setPersonalEmail(
                employeeActualizado.getPersonalEmail());

        employee.setInstitutionalEmail(
                employeeActualizado.getInstitutionalEmail());

        employee.setJobTitle(
                employeeActualizado.getJobTitle());

        employee.setDependencyId(
                employeeActualizado.getDependencyId());

        employee.setPhotoUrl(
                employeeActualizado.getPhotoUrl());

        employee.setEmploymentStatus(
                employeeActualizado.getEmploymentStatus());

        employee.setHireDate(
                employeeActualizado.getHireDate());

        employee.setEndDate(
                employeeActualizado.getEndDate());

        employee.setContractType(
                employeeActualizado.getContractType());

        employee.setEps(
                employeeActualizado.getEps());

        employee.setSalary(
                employeeActualizado.getSalary());

        employee.setAccountNumber(
                employeeActualizado.getAccountNumber());

        aplicarDependencia(employee);

        return repository.save(employee);

    }

    private void aplicarDependencia(Employee employee) {
        if (employee == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Los datos del empleado son obligatorios.");
        }

        if (esPasanteOEstudiante(employee)) {
            Dependency pasantesSena = dependencyRepository.findByParentIdIsNullOrderByNameAsc().stream()
                    .filter(Dependency::isActive)
                    .filter(dependency -> normalizar(dependency.getName()).equals("pasantessena"))
                    .findFirst()
                    .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                            "No existe una dependencia activa de Pasantes SENA."));
            employee.setDependencyId(pasantesSena.getId());
            return;
        }

        if (employee.getDependencyId() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Seleccione la dependencia del empleado.");
        }

        Dependency dependency = dependencyRepository.findById(employee.getDependencyId())
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                        "La dependencia seleccionada no existe."));
        if (!dependency.isActive()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "La dependencia seleccionada está inactiva.");
        }
    }

    private boolean esPasanteOEstudiante(Employee employee) {
        String textoLaboral = ((employee.getJobTitle() == null ? "" : employee.getJobTitle()) + " "
                + (employee.getContractType() == null ? "" : employee.getContractType()));
        String textoNormalizado = Normalizer.normalize(textoLaboral, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT);
        return INTERN_OR_STUDENT.matcher(textoNormalizado).find();
    }

    private String normalizar(String texto) {
        if (texto == null) return "";
        return Normalizer.normalize(texto, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]", "");
    }

}
