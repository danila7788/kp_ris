package org.example.lawyer_platform.repository;

import org.example.lawyer_platform.domain.ForumQuestion;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ForumQuestionRepository extends JpaRepository<ForumQuestion, UUID> {
    void deleteByAuthorId(UUID authorId);

    Page<ForumQuestion> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
