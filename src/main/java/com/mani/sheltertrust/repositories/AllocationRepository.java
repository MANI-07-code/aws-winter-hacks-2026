package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.Allocation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AllocationRepository extends JpaRepository<Allocation, UUID> {
}
