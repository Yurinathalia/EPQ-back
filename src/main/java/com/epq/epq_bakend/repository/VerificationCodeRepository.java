package com.epq.epq_bakend.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.epq.epq_bakend.entity.VerificationCode;

public interface VerificationCodeRepository extends JpaRepository<VerificationCode, Long> {

    Optional<VerificationCode> findByEmailIgnoreCase(String email);
    
}
