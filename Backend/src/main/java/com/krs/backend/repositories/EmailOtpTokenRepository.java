package com.krs.backend.repositories;

import com.krs.backend.models.EmailOtpToken;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface EmailOtpTokenRepository extends JpaRepository<EmailOtpToken, Long> {
    Optional<EmailOtpToken> findByChallengeToken(String challengeToken);
}
