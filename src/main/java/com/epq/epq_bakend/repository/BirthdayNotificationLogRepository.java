package com.epq.epq_bakend.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import com.epq.epq_bakend.entity.BirthdayNotificationLog;

public interface BirthdayNotificationLogRepository extends JpaRepository<BirthdayNotificationLog, Long>{
     boolean existsByEmployeeIdAndBirthdayYearAndChannelAndStatus(
            Long employeeId, Integer birthdayYear, String channel, String status);

     boolean existsByEmployeeIdAndBirthdayYearAndStatus(
            Long employeeId, Integer birthdayYear, String status);

    List<BirthdayNotificationLog> findTop100ByOrderByCreatedAtDesc();
}
