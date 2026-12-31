package com.krs.backend.repositories;

import com.krs.backend.models.Project;
import com.krs.backend.models.ProjectLocation;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Repository
public interface ProjectRepository extends JpaRepository<Project, Long>, JpaSpecificationExecutor<Project> {

    List<Project> findAll();

    Optional<Project> findById(Long id);

    boolean existsByTenderId(String tenderId);

    boolean existsByTenderIdAndIdNot(String tenderId, Long id);

    boolean existsByNoticeNo(String noticeNo);

    List<Project> findByArchivedToNewTenderFalseOrArchivedToNewTenderIsNull();

    @Query("SELECT DISTINCT p.tenderId FROM Project p WHERE p.tenderId IS NOT NULL AND p.tenderId != '' AND (p.archivedToNewTender IS NULL OR p.archivedToNewTender = false)")
    Set<String> findAllExistingTenderIds();

    @Query("SELECT DISTINCT p.noticeNo FROM Project p WHERE p.noticeNo IS NOT NULL AND p.noticeNo != ''")
    Set<String> findAllExistingNoticeNos();

    @Query("SELECT DISTINCT p.packageNo FROM Project p WHERE p.packageNo IS NOT NULL AND p.packageNo != ''")
    Set<String> findAllExistingPackageNos();

    @Query("SELECT COUNT(p), " +
           "COALESCE(SUM(CASE WHEN LOWER(COALESCE(p.status, '')) IN ('completed', 'work completed') THEN 0 ELSE 1 END), 0), " +
           "COALESCE(SUM(CASE WHEN LOWER(COALESCE(p.status, '')) IN ('completed', 'work completed') THEN 1 ELSE 0 END), 0), " +
           "COALESCE(SUM(COALESCE(p.finalContractAmount, p.tenderedCost, p.estimatedTenderCost, 0)), 0) " +
           "FROM Project p WHERE p.archivedToNewTender IS NULL OR p.archivedToNewTender = false")
    Object[] summarizeActiveProjects();

    @Query("SELECT p FROM Project p " +
           "WHERE (p.archivedToNewTender IS NULL OR p.archivedToNewTender = false) " +
           "ORDER BY p.id DESC")
    List<Project> findRecentActiveProjects(Pageable pageable);

    @Query("SELECT p FROM Project p " +
           "WHERE (p.archivedToNewTender IS NULL OR p.archivedToNewTender = false) " +
           "AND (:mode = 'ALL' " +
           "  OR (:mode = 'RUNNING' AND LOWER(COALESCE(p.status, '')) NOT IN ('completed', 'work completed')) " +
           "  OR (:mode = 'COMPLETED' AND LOWER(COALESCE(p.status, '')) IN ('completed', 'work completed')) " +
           "  OR (:mode = 'CONTAINS' AND LOWER(COALESCE(p.status, '')) LIKE LOWER(CONCAT('%', CAST(:statusLike AS string), '%')))) " +
           "ORDER BY p.id DESC")
    List<Project> findActiveProjectsByMode(@Param("mode") String mode, @Param("statusLike") String statusLike, Pageable pageable);

    @Query("SELECT p FROM Project p " +
           "WHERE (p.archivedToNewTender IS NULL OR p.archivedToNewTender = false) " +
           "ORDER BY COALESCE(p.finalContractAmount, p.tenderedCost, p.estimatedTenderCost, 0) DESC, p.id DESC")
    List<Project> findTopActiveProjectsByCostDesc(Pageable pageable);

    @Query("SELECT p FROM Project p " +
           "WHERE (p.archivedToNewTender IS NULL OR p.archivedToNewTender = false) " +
           "ORDER BY COALESCE(p.finalContractAmount, p.tenderedCost, p.estimatedTenderCost, 0) ASC, p.id DESC")
    List<Project> findTopActiveProjectsByCostAsc(Pageable pageable);

    @Query("SELECT p FROM Project p " +
           "WHERE (p.archivedToNewTender IS NULL OR p.archivedToNewTender = false) " +
           "AND LOWER(COALESCE(p.negotiationDone, 'no')) = LOWER(:state) " +
           "ORDER BY p.id DESC")
    List<Project> findByNegotiationStateBounded(@Param("state") String state, Pageable pageable);

    @Query("SELECT COUNT(p), COALESCE(SUM(COALESCE(p.negotiationReductionAmount, 0)), 0) " +
           "FROM Project p WHERE (p.archivedToNewTender IS NULL OR p.archivedToNewTender = false) " +
           "AND LOWER(COALESCE(p.negotiationDone, 'no')) = 'yes'")
    Object[] summarizeCompletedNegotiations();

    @Query("SELECT COUNT(p) FROM Project p " +
           "WHERE (p.archivedToNewTender IS NULL OR p.archivedToNewTender = false) " +
           "AND LOWER(COALESCE(p.negotiationDone, 'no')) = 'pending'")
    long countNegotiationPending();

    @Query("SELECT p FROM Project p " +
           "WHERE (p.archivedToNewTender IS NULL OR p.archivedToNewTender = false) " +
           "AND UPPER(COALESCE(p.sdMode, '')) = 'BG' " +
           "ORDER BY p.id DESC")
    List<Project> findBgProjectsBounded(Pageable pageable);

    @Query("SELECT p FROM Project p " +
           "WHERE (p.archivedToNewTender IS NULL OR p.archivedToNewTender = false) " +
           "AND COALESCE(p.emdConvertedToSd, false) = true " +
           "ORDER BY p.id DESC")
    List<Project> findEmdConvertedToSdBounded(Pageable pageable);

    @Query("SELECT DISTINCT p FROM Project p LEFT JOIN p.locations loc " +
           "WHERE (p.archivedToNewTender IS NULL OR p.archivedToNewTender = false) AND (" +
           "  LOWER(COALESCE(p.tenderId, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%')) OR " +
           "  LOWER(COALESCE(p.packageNo, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%')) OR " +
           "  LOWER(COALESCE(p.workOrderNumber, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%')) OR " +
           "  LOWER(COALESCE(p.nameOfWork, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%')) OR " +
           "  LOWER(COALESCE(p.refPerson, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%')) OR " +
           "  LOWER(COALESCE(p.relatedTo, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%')) OR " +
           "  LOWER(COALESCE(loc.schoolName, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%')) OR " +
           "  LOWER(COALESCE(loc.villageName, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%')) OR " +
           "  LOWER(COALESCE(loc.district, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%')) OR " +
           "  LOWER(COALESCE(loc.taluka, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%'))" +
           ") ORDER BY p.id DESC")
    List<Project> searchActiveProjectsBounded(@Param("term") String term, Pageable pageable);

    @Query("SELECT loc FROM ProjectLocation loc JOIN FETCH loc.project p " +
           "WHERE (p.archivedToNewTender IS NULL OR p.archivedToNewTender = false) " +
           "AND LOWER(COALESCE(p.status, '')) NOT IN ('completed', 'work completed') " +
           "AND loc.isCompleted = false " +
           "AND LOWER(COALESCE(loc.status, '')) NOT IN ('completed', 'work completed') " +
           "AND loc.closedDate IS NOT NULL " +
           "AND loc.closedDate <= :cutoff " +
           "ORDER BY loc.closedDate ASC")
    List<ProjectLocation> findOpenSubSiteAlertsBounded(@Param("cutoff") LocalDate cutoff, Pageable pageable);

    @Query("SELECT p FROM Project p " +
           "WHERE (p.archivedToNewTender IS NULL OR p.archivedToNewTender = false) " +
           "AND LOWER(COALESCE(p.status, '')) NOT IN ('completed', 'work completed') " +
           "AND p.locations IS EMPTY " +
           "AND (p.completionDateExtended IS NOT NULL OR p.timeLimitExtension IS NOT NULL) " +
           "AND COALESCE(p.completionDateExtended, p.timeLimitExtension) <= :cutoff " +
           "ORDER BY COALESCE(p.completionDateExtended, p.timeLimitExtension) ASC")
    List<Project> findOpenProjectLevelAlertsBounded(@Param("cutoff") LocalDate cutoff, Pageable pageable);
}
