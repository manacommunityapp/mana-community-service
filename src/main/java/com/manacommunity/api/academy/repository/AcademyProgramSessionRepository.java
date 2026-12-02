package com.manacommunity.api.academy.repository;

import com.manacommunity.api.academy.entity.AcademyProgramSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AcademyProgramSessionRepository extends JpaRepository<AcademyProgramSession, Long> {
    List<AcademyProgramSession> findByProgramIdOrderBySessionOrderAsc(Long programId);
    List<AcademyProgramSession> findByProgramIdInOrderBySessionOrderAsc(List<Long> programIds);
    Optional<AcademyProgramSession> findByQrCheckInToken(String qrCheckInToken);
}
