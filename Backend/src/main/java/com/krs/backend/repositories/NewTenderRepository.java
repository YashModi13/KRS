package com.krs.backend.repositories;

import com.krs.backend.models.NewTender;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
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

    @Query("SELECT " +
           "COALESCE(SUM(CASE WHEN LOWER(COALESCE(t.submissionStatus, '')) = 'submitted' THEN 1 ELSE 0 END), 0), " +
           "COALESCE(SUM(CASE WHEN LOWER(COALESCE(t.submissionStatus, '')) = 'submitted' AND LOWER(COALESCE(t.tenderResult, '')) = 'awarded' THEN 1 ELSE 0 END), 0), " +
           "COALESCE(SUM(CASE WHEN LOWER(COALESCE(t.submissionStatus, '')) = 'submitted' AND LOWER(COALESCE(t.tenderResult, '')) = 'not awarded' THEN 1 ELSE 0 END), 0), " +
           "COALESCE(SUM(CASE WHEN t.awardedProjectId IS NULL AND LOWER(COALESCE(t.submissionStatus, '')) <> 'submitted' THEN 1 ELSE 0 END), 0), " +
           "COALESCE(SUM(CASE WHEN t.awardedProjectId IS NULL AND LOWER(COALESCE(t.tenderResult, '')) = 'not awarded' AND LOWER(COALESCE(t.emdStatus, '')) = 'pending' THEN 1 ELSE 0 END), 0), " +
           "COALESCE(SUM(CASE WHEN t.awardedProjectId IS NULL AND LOWER(COALESCE(t.tenderResult, '')) = 'not awarded' AND LOWER(COALESCE(t.emdStatus, '')) = 'pending' THEN COALESCE(t.emdAmt, 0) ELSE 0 END), 0) " +
           "FROM NewTender t")
    Object[] summarizeNewTenders();

    @Query("SELECT t FROM NewTender t WHERE t.awardedProjectId IS NULL ORDER BY t.id DESC")
    List<NewTender> findVisibleTendersBounded(Pageable pageable);

    @Query("SELECT t FROM NewTender t " +
           "WHERE t.awardedProjectId IS NULL " +
           "AND LOWER(COALESCE(t.submissionStatus, '')) <> 'submitted' " +
           "ORDER BY t.lastSubmissionDatetime ASC NULLS LAST, t.id DESC")
    List<NewTender> findUpcomingNotSubmittedBounded(Pageable pageable);

    @Query("SELECT t FROM NewTender t " +
           "WHERE t.awardedProjectId IS NULL " +
           "AND LOWER(COALESCE(t.tenderResult, '')) = 'not awarded' " +
           "AND LOWER(COALESCE(t.emdStatus, '')) = 'pending' " +
           "ORDER BY t.id DESC")
    List<NewTender> findNotAwardedEmdPendingBounded(Pageable pageable);

    @Query("SELECT t FROM NewTender t WHERE t.awardedProjectId IS NULL ORDER BY COALESCE(t.emdAmt, 0) DESC, t.id DESC")
    List<NewTender> findVisibleByEmdDesc(Pageable pageable);

    @Query("SELECT t FROM NewTender t WHERE t.awardedProjectId IS NULL ORDER BY COALESCE(t.emdAmt, 0) ASC, t.id DESC")
    List<NewTender> findVisibleByEmdAsc(Pageable pageable);

    @Query("SELECT LOWER(TRIM(t.tenderId)) FROM NewTender t WHERE t.tenderId IS NOT NULL AND LOWER(TRIM(t.tenderId)) IN :ids")
    List<String> findExistingTenderIdsLower(@Param("ids") java.util.Collection<String> ids);

    @Query("SELECT t FROM NewTender t WHERE t.awardedProjectId IS NULL AND (" +
           "  LOWER(COALESCE(t.tenderId, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%')) OR " +
           "  LOWER(COALESCE(t.packageNo, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%')) OR " +
           "  LOWER(COALESCE(t.noticeNo, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%')) OR " +
           "  LOWER(COALESCE(t.nameOfWork, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%')) OR " +
           "  LOWER(COALESCE(t.ourPosition, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%'))" +
           ") ORDER BY t.id DESC")
    List<NewTender> searchVisibleTendersBounded(@Param("term") String term, Pageable pageable);
}
