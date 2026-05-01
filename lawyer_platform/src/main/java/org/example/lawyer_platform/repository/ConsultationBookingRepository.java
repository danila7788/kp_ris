package org.example.lawyer_platform.repository;

import org.example.lawyer_platform.domain.ConsultationBooking;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConsultationBookingRepository extends JpaRepository<ConsultationBooking, UUID> {
    List<ConsultationBooking> findBySlotStartAtBetweenAndSlotBookedTrue(LocalDateTime from, LocalDateTime to);

    List<ConsultationBooking> findByLawyerIdAndSlotStartAtBetween(UUID lawyerId, LocalDateTime from, LocalDateTime to);

    Optional<ConsultationBooking> findByIdAndClientId(UUID id, UUID clientId);

    List<ConsultationBooking> findByClientId(UUID clientId);

    List<ConsultationBooking> findByLawyerId(UUID lawyerId);

    void deleteByClientId(UUID clientId);

    void deleteByLawyerId(UUID lawyerId);
}
