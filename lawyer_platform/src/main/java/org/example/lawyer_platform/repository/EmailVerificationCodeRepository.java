package org.example.lawyer_platform.repository;

import org.example.lawyer_platform.domain.EmailVerificationCode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface EmailVerificationCodeRepository extends JpaRepository<EmailVerificationCode, UUID> {
    Optional<EmailVerificationCode> findTopByUserEmailAndUsedFalseOrderByExpiresAtDesc(String email);

    Optional<EmailVerificationCode> findByUserEmailAndCodeAndUsedFalse(String email, String code);

    void deleteByUserId(UUID userId);
}
