package com.krs.backend.repositories;

import com.krs.backend.models.NewTender;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface NewTenderRepository extends JpaRepository<NewTender, Long> {
    boolean existsByTenderId(String tenderId);
    boolean existsByTenderIdAndIdNot(String tenderId, Long id);
    Optional<NewTender> findByAwardedProjectId(Long awardedProjectId);
    Optional<NewTender> findBySavedProjectId(Long savedProjectId);
    Optional<NewTender> findByTenderIdIgnoreCase(String tenderId);
    List<NewTender> findAllByOrderByIdDesc();
}
