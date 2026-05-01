package org.example.lawyer_platform.repository;

import org.example.lawyer_platform.domain.RoleType;
import org.example.lawyer_platform.domain.UserAccount;
import org.example.lawyer_platform.domain.UserStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<UserAccount, UUID> {
    Optional<UserAccount> findByEmail(String email);

    Page<UserAccount> findByRolesContainsAndStatus(RoleType role, UserStatus status, Pageable pageable);
}
