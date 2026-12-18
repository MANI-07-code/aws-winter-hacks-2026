package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.AllocationPlan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AllocationPlanRepository extends JpaRepository<AllocationPlan, UUID> {
}
