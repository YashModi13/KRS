package com.krs.backend.repositories;

import com.krs.backend.models.RabFdr;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RabFdrRepository extends JpaRepository<RabFdr, Long> {

    @Query("SELECT r FROM RabFdr r JOIN FETCH r.project p ORDER BY r.releaseDueDate ASC NULLS LAST, r.id DESC")
    List<RabFdr> findAllWithProject();

    @Query("SELECT r FROM RabFdr r JOIN FETCH r.project p WHERE p.id = :projectId ORDER BY r.raBillDate DESC NULLS LAST, r.id DESC")
    List<RabFdr> findByProjectIdWithProject(Long projectId);

    List<RabFdr> findByRaBillId(Long raBillId);
}
