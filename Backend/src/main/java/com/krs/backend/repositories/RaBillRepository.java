package com.krs.backend.repositories;

import com.krs.backend.models.RaBill;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RaBillRepository extends JpaRepository<RaBill, Long> {
    List<RaBill> findByProjectId(Long projectId);
    List<RaBill> findByProjectIdOrderByBillSequenceNoAscIdAsc(Long projectId);
    List<RaBill> findAllByOrderByUpdatedAtDescIdDesc();

    @Query("SELECT b.project.id, COUNT(b), " +
           "COALESCE(SUM(COALESCE(b.grossBillAmount, b.totalRaBillAmount, 0)), 0), " +
           "COALESCE(SUM(COALESCE(b.netPayment, 0)), 0), " +
           "COALESCE(SUM(COALESCE(b.withheldAmount, 0) - COALESCE(b.withheldRelease, 0)), 0) " +
           "FROM RaBill b WHERE b.project IS NOT NULL GROUP BY b.project.id")
    List<Object[]> summarizeByProject();

    @Query("SELECT COUNT(b), " +
           "COALESCE(SUM(COALESCE(b.grossBillAmount, b.totalRaBillAmount, 0)), 0), " +
           "COALESCE(SUM(COALESCE(b.netPayment, 0)), 0) " +
           "FROM RaBill b")
    Object[] summarizeAllBills();

    @Query("SELECT COALESCE(b.status, '-'), COUNT(b) FROM RaBill b GROUP BY COALESCE(b.status, '-')")
    List<Object[]> countBillsByStatus();

    @Query("SELECT COUNT(b), COALESCE(SUM(COALESCE(b.grossBillAmount, b.totalRaBillAmount, 0)), 0) " +
           "FROM RaBill b WHERE b.project.id = :projectId")
    Object[] summarizeProjectBills(@Param("projectId") Long projectId);

    @Query("SELECT b FROM RaBill b LEFT JOIN FETCH b.project ORDER BY b.updatedAt DESC NULLS LAST, b.id DESC")
    List<RaBill> findRecentBills(Pageable pageable);

    @Query("SELECT b FROM RaBill b LEFT JOIN FETCH b.project WHERE b.project.id = :projectId ORDER BY b.dateOfBill DESC NULLS LAST, b.id DESC")
    List<RaBill> findProjectBillsBounded(@Param("projectId") Long projectId, Pageable pageable);

    @Query("SELECT b FROM RaBill b LEFT JOIN FETCH b.project " +
           "ORDER BY COALESCE(b.grossBillAmount, b.totalRaBillAmount, 0) DESC, b.id DESC")
    List<RaBill> findTopBillsByGrossDesc(Pageable pageable);

    @Query("SELECT b FROM RaBill b LEFT JOIN FETCH b.project " +
           "ORDER BY COALESCE(b.grossBillAmount, b.totalRaBillAmount, 0) ASC, b.id DESC")
    List<RaBill> findTopBillsByGrossAsc(Pageable pageable);

    @Query("SELECT b FROM RaBill b LEFT JOIN FETCH b.project " +
           "WHERE LOWER(COALESCE(b.raBillNumber, '')) LIKE LOWER(CONCAT('%', CAST(:term AS string), '%')) " +
           "ORDER BY b.updatedAt DESC NULLS LAST, b.id DESC")
    List<RaBill> searchByBillNumberBounded(@Param("term") String term, Pageable pageable);
}
