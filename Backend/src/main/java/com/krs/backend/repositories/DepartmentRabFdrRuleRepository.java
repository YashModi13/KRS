package com.krs.backend.repositories;

import com.krs.backend.models.DepartmentRabFdrRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface DepartmentRabFdrRuleRepository extends JpaRepository<DepartmentRabFdrRule, Long> {

    Optional<DepartmentRabFdrRule> findByDepartmentId(Long departmentId);

    Optional<DepartmentRabFdrRule> findByDepartmentNameIgnoreCase(String departmentName);

    List<DepartmentRabFdrRule> findAllByOrderByDepartmentNameAsc();
}
