package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.AssistanceRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface AssistanceRequestRepository extends JpaRepository<AssistanceRequest, UUID> {
    List<AssistanceRequest> findAllByWorkerId(UUID workerId);
}
