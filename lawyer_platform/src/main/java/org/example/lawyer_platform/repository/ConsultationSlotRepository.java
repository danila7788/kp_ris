package org.example.lawyer_platform.repository;

import org.example.lawyer_platform.domain.ConsultationSlot;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ConsultationSlotRepository extends JpaRepository<ConsultationSlot, UUID> {
    Page<ConsultationSlot> findByLawyerIdAndBookedFalse(UUID lawyerId, Pageable pageable);

    void deleteByLawyerId(UUID lawyerId);
}
