package com.krs.backend.repositories;

import com.krs.backend.models.EmailLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;

public interface EmailLogRepository extends JpaRepository<EmailLog, Long> {
    long countBySentDateAndStatus(LocalDate sentDate, String status);
    Page<EmailLog> findAllByOrderByCreatedAtDescIdDesc(Pageable pageable);
}
