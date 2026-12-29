package com.krs.backend.repositories;

import com.krs.backend.models.AiChatSession;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AiChatSessionRepository extends JpaRepository<AiChatSession, Long> {
    List<AiChatSession> findByUserIdOrderByUpdatedAtDescIdDesc(Long userId);
    Optional<AiChatSession> findByIdAndUserId(Long id, Long userId);
    void deleteByUserId(Long userId);
}
