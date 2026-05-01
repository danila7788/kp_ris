package org.example.lawyer_platform.repository;

import org.example.lawyer_platform.domain.ForumAnswer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ForumAnswerRepository extends JpaRepository<ForumAnswer, UUID> {
    List<ForumAnswer> findByQuestionId(UUID questionId);

    void deleteByLawyerId(UUID lawyerId);
}
