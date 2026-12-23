package com.krs.backend.repositories;

import com.krs.backend.models.RaBill;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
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
}
