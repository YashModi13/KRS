package com.krs.backend.repositories;

import com.krs.backend.models.ProjectDeposit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ProjectDepositRepository extends JpaRepository<ProjectDeposit, Long> {
    List<ProjectDeposit> findByProjectId(Long projectId);
    Optional<ProjectDeposit> findByProjectIdAndDepositType(Long projectId, String depositType);
    List<ProjectDeposit> findAllByOrderByProjectIdDescDepositTypeAsc();
}
