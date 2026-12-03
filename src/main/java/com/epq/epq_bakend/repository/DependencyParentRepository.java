package com.epq.epq_bakend.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.epq.epq_bakend.entity.DependencyParent;

public interface DependencyParentRepository extends JpaRepository<DependencyParent, Long> {
    long countByActiveTrue();

    List<DependencyParent> findAllByOrderByNameAsc();
}
