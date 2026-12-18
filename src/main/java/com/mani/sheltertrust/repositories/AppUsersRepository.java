package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.AppUsers;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AppUsersRepository extends JpaRepository<AppUsers, UUID> {
}
