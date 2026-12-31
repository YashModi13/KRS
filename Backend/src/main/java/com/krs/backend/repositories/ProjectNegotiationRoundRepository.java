package com.krs.backend.repositories;

import com.krs.backend.models.ProjectNegotiationRound;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ProjectNegotiationRoundRepository extends JpaRepository<ProjectNegotiationRound, Long> {

    List<ProjectNegotiationRound> findByProjectIdOrderByRoundNumberAscIdAsc(Long projectId);
}
