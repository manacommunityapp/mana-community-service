package com.manacommunity.api.sports.repository;

import com.manacommunity.api.sports.model.SportsDugoutComment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SportsDugoutCommentRepository extends JpaRepository<SportsDugoutComment, Long> {
    List<SportsDugoutComment> findByPostIdOrderByCreatedAtAsc(Long postId);
}
