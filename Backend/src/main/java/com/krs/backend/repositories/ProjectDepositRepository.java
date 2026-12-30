package com.krs.backend.repositories;

import com.krs.backend.models.ProjectDeposit;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ProjectDepositRepository extends JpaRepository<ProjectDeposit, Long> {
    List<ProjectDeposit> findByProjectId(Long projectId);
    Optional<ProjectDeposit> findByProjectIdAndDepositType(Long projectId, String depositType);
    List<ProjectDeposit> findAllByOrderByProjectIdDescDepositTypeAsc();

    @Query("SELECT COUNT(d), " +
           "COALESCE(SUM(CASE WHEN LOWER(COALESCE(d.status, '')) = 'received' THEN d.amount ELSE 0 END), 0), " +
           "COALESCE(SUM(CASE WHEN LOWER(COALESCE(d.status, '')) <> 'received' THEN d.amount ELSE 0 END), 0) " +
           "FROM ProjectDeposit d WHERE d.amount IS NOT NULL AND d.amount > 0")
    Object[] summarizePositiveDeposits();

    @Query("SELECT COUNT(d), " +
           "COALESCE(SUM(d.amount), 0), " +
           "COALESCE(SUM(CASE WHEN LOWER(COALESCE(d.status, '')) = 'received' THEN d.amount ELSE 0 END), 0), " +
           "COALESCE(SUM(CASE WHEN LOWER(COALESCE(d.status, '')) <> 'received' THEN d.amount ELSE 0 END), 0), " +
           "COALESCE(SUM(CASE WHEN LOWER(COALESCE(d.status, '')) = 'received' THEN 1 ELSE 0 END), 0), " +
           "COALESCE(SUM(CASE WHEN LOWER(COALESCE(d.status, '')) <> 'received' THEN 1 ELSE 0 END), 0) " +
           "FROM ProjectDeposit d WHERE d.amount IS NOT NULL AND d.amount > 0 " +
           "AND LOWER(COALESCE(d.depositType, '')) IN :types")
    Object[] summarizePositiveByTypes(@Param("types") List<String> types);

    @Query("SELECT d FROM ProjectDeposit d JOIN FETCH d.project " +
           "WHERE d.amount IS NOT NULL AND d.amount > 0 " +
           "AND LOWER(COALESCE(d.depositType, '')) IN :types " +
           "AND (:statusMode = 'ALL' " +
           "  OR (:statusMode = 'RECEIVED' AND LOWER(COALESCE(d.status, '')) = 'received') " +
           "  OR (:statusMode = 'PENDING' AND LOWER(COALESCE(d.status, '')) <> 'received')) " +
           "ORDER BY d.id DESC")
    List<ProjectDeposit> findPositiveByTypesBounded(
            @Param("types") List<String> types,
            @Param("statusMode") String statusMode,
            Pageable pageable
    );

    @Query("SELECT COALESCE(d.depositType, '-'), COALESCE(SUM(d.amount), 0) " +
           "FROM ProjectDeposit d WHERE d.amount IS NOT NULL AND d.amount > 0 " +
           "GROUP BY COALESCE(d.depositType, '-')")
    List<Object[]> summarizePositiveDepositsByType();

    @Query("SELECT d FROM ProjectDeposit d JOIN FETCH d.project " +
           "WHERE d.amount IS NOT NULL AND d.amount > 0 " +
           "AND (:typeFilter IS NULL OR LOWER(COALESCE(d.depositType, '')) = LOWER(CAST(:typeFilter AS string))) " +
           "AND (:statusMode = 'ALL' " +
           "  OR (:statusMode = 'RECEIVED' AND LOWER(COALESCE(d.status, '')) = 'received') " +
           "  OR (:statusMode = 'PENDING' AND LOWER(COALESCE(d.status, '')) <> 'received')) " +
           "ORDER BY d.id DESC")
    List<ProjectDeposit> findPositiveDepositsBounded(
            @Param("typeFilter") String typeFilter,
            @Param("statusMode") String statusMode,
            Pageable pageable
    );

    @Query("SELECT d FROM ProjectDeposit d " +
           "WHERE d.project.id = :projectId AND d.amount IS NOT NULL AND d.amount > 0 " +
           "ORDER BY d.depositType ASC")
    List<ProjectDeposit> findPositiveByProjectIdBounded(@Param("projectId") Long projectId, Pageable pageable);

    @Query("SELECT d FROM ProjectDeposit d JOIN FETCH d.project p " +
           "WHERE d.amount IS NOT NULL AND d.amount > 0 " +
           "AND d.depositType IN ('SD', 'RM_FIRST', 'RM_LAST') " +
           "AND (p.archivedToNewTender IS NULL OR p.archivedToNewTender = false) " +
           "AND NOT (LOWER(COALESCE(d.status, '')) = 'received' AND d.releaseDate IS NOT NULL) " +
           "ORDER BY d.id DESC")
    List<ProjectDeposit> findOpenSdRmAlertCandidatesBounded(Pageable pageable);
}
