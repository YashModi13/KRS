package com.krs.backend.repositories;

import com.krs.backend.models.AiChatMessage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AiChatMessageRepository extends JpaRepository<AiChatMessage, Long> {
    List<AiChatMessage> findBySessionIdOrderByIdAsc(Long sessionId);
    long countBySessionId(Long sessionId);
    void deleteBySessionId(Long sessionId);
}
