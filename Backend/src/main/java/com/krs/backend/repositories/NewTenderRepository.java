package com.krs.backend.repositories;

import com.krs.backend.models.NewTender;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface NewTenderRepository extends JpaRepository<NewTender, Long> {
    boolean existsByTenderId(String tenderId);
    boolean existsByTenderIdAndIdNot(String tenderId, Long id);
    List<NewTender> findAllByOrderByIdDesc();
}
