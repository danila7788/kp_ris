package org.example.lawyer_platform.repository;

import org.example.lawyer_platform.domain.LawyerReview;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ReviewRepository extends JpaRepository<LawyerReview, UUID> {
    List<LawyerReview> findByLawyerId(UUID lawyerId);

    void deleteByClientId(UUID clientId);

    void deleteByLawyerId(UUID lawyerId);
}
