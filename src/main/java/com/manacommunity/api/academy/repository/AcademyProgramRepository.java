package com.manacommunity.api.academy.repository;

import com.manacommunity.api.academy.entity.AcademyProgram;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AcademyProgramRepository extends JpaRepository<AcademyProgram, Long> {
    List<AcademyProgram> findByCommunityIdOrderByCreatedAtDesc(Long communityId);
    List<AcademyProgram> findByCommunityIdAndCategoryOrderByCreatedAtDesc(Long communityId, String category);
    List<AcademyProgram> findByCommunityIdAndStatusOrderByCreatedAtDesc(Long communityId, String status);
    List<AcademyProgram> findByCommunityIdAndStatusNotOrderByCreatedAtDesc(Long communityId, String status);
    Page<AcademyProgram> findByCommunityIdOrderByCreatedAtDesc(Long communityId, Pageable pageable);
    Page<AcademyProgram> findByCommunityIdAndCategoryOrderByCreatedAtDesc(Long communityId, String category, Pageable pageable);
    Page<AcademyProgram> findByCommunityIdAndStatusOrderByCreatedAtDesc(Long communityId, String status, Pageable pageable);
    Optional<AcademyProgram> findByIdAndCommunityId(Long id, Long communityId);
    List<AcademyProgram> findByCommunityIdAndInstructorIdOrderByCreatedAtDesc(Long communityId, Long instructorId);
    long countByCommunityId(Long communityId);
    long countByCommunityIdAndInstructorIdAndStatus(Long communityId, Long instructorId, String status);
    long countByCommunityIdAndStatus(Long communityId, String status);

    @Query("SELECT p FROM AcademyProgram p WHERE p.communityId = :communityId AND (" +
            "LOWER(p.title) LIKE LOWER(CONCAT('%', :q, '%')) OR " +
            "LOWER(COALESCE(p.description, '')) LIKE LOWER(CONCAT('%', :q, '%')) OR " +
            "LOWER(COALESCE(p.summary, '')) LIKE LOWER(CONCAT('%', :q, '%')) OR " +
            "LOWER(COALESCE(p.tags, '')) LIKE LOWER(CONCAT('%', :q, '%')) OR " +
            "LOWER(COALESCE(p.instructorName, '')) LIKE LOWER(CONCAT('%', :q, '%'))) " +
            "ORDER BY p.createdAt DESC")
    List<AcademyProgram> searchInCommunity(@Param("communityId") Long communityId, @Param("q") String query);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM AcademyProgram p WHERE p.id = :id AND p.communityId = :communityId")
    Optional<AcademyProgram> findForUpdateByIdAndCommunityId(@Param("id") Long id, @Param("communityId") Long communityId);
}
