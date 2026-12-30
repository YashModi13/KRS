package com.krs.backend.repositories;

import com.krs.backend.models.Approval;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

@Repository
public interface ApprovalRepository extends JpaRepository<Approval, Long> {
    List<Approval> findByProjectId(Long projectId);

    @Query("SELECT COUNT(a), COALESCE(SUM(COALESCE(a.amount, 0)), 0) FROM Approval a")
    Object[] summarizeApprovals();

    @Query("SELECT COALESCE(SUM(COALESCE(a.amount, 0)), 0) FROM Approval a WHERE a.project.id = :projectId")
    BigDecimal sumAmountByProjectId(@Param("projectId") Long projectId);

    @Query("SELECT a.project.id, COALESCE(SUM(COALESCE(a.amount, 0)), 0) " +
           "FROM Approval a WHERE a.project.id IN :projectIds GROUP BY a.project.id")
    List<Object[]> sumAmountByProjectIds(@Param("projectIds") List<Long> projectIds);

    @Query("SELECT a FROM Approval a LEFT JOIN FETCH a.project ORDER BY a.approvalDate DESC NULLS LAST, a.id DESC")
    List<Approval> findRecentApprovals(Pageable pageable);
}
