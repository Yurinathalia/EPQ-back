package com.epq.epq_bakend.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import com.epq.epq_bakend.entity.BirthdaySettings;

public interface BirthdaySettingsRepository extends JpaRepository<BirthdaySettings, Long> {
}
