package org.example.lawyer_platform.repository;

import org.example.lawyer_platform.domain.AvailabilityPeriod;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AvailabilityPeriodRepository extends JpaRepository<AvailabilityPeriod, UUID> {
    List<AvailabilityPeriod> findByLawyerId(UUID lawyerId);

    void deleteByLawyerId(UUID lawyerId);
}
