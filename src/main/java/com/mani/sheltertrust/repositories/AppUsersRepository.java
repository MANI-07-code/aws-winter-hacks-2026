package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.entities.AppUsers;
import com.mani.sheltertrust.enums.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface AppUsersRepository extends JpaRepository<AppUsers, UUID> {
    @Query(value = """
            select exists (select 1 from app_user where lower(email collate "C") = :email)
            """, nativeQuery = true)
    boolean existsByNormalizedEmail(@Param("email") String email);

    @Query("select account.role from AppUsers account where account.id = :userId")
    Optional<Role> findCurrentRole(@Param("userId") UUID userId);

    @Query(value = """
            select * from app_user where lower(email collate "C") = :email
            """, nativeQuery = true)
    Optional<AppUsers> findByNormalizedEmail(@Param("email") String email);
}
