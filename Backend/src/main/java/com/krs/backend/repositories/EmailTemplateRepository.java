package com.krs.backend.repositories;

import com.krs.backend.models.EmailTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface EmailTemplateRepository extends JpaRepository<EmailTemplate, Long> {
    Optional<EmailTemplate> findByTemplateCodeIgnoreCase(String templateCode);
    Optional<EmailTemplate> findByTemplateCodeIgnoreCaseAndIsActiveTrue(String templateCode);
    List<EmailTemplate> findAllByOrderByTemplateCodeAsc();
}
