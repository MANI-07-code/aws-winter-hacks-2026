package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.ResourceTransfer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ResourceTransferRepository extends JpaRepository<ResourceTransfer, UUID> {
}
