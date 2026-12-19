package com.mani.sheltertrust.repositories;

import com.mani.sheltertrust.dto.response.CoordinatorOption;
import com.mani.sheltertrust.entities.AppUsers;
import com.mani.sheltertrust.enums.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppUsersRepository extends JpaRepository<AppUsers, UUID> {
    @Query(value = """
            select exists (select 1 from app_user where lower(email collate "C") = :email)
            """, nativeQuery = true)
    boolean existsByNormalizedEmail(@Param("email") String email);

    interface AuthenticationState {
        Role getRole();
        long getCredentialVersion();
        boolean getPasswordChangeRequired();
    }

    @Query("""
            select account.role as role, account.credentialVersion as credentialVersion,
                account.passwordChangeRequired as passwordChangeRequired
            from AppUsers account where account.id = :userId
            """)
    Optional<AuthenticationState> findAuthenticationState(@Param("userId") UUID userId);

    @Modifying
    @Query("""
            update AppUsers account set account.passwordHash = :hash, account.passwordChangeRequired = false,
                account.credentialVersion = account.credentialVersion + 1
            where account.id = :userId and account.credentialVersion = :version
            """)
    int changePassword(@Param("userId") UUID userId, @Param("version") long version, @Param("hash") String hash);

    @Query(value = "select 1 from pg_advisory_xact_lock(73125, 1)", nativeQuery = true)
    int lockInitialAdminProvisioning();

    Optional<AppUsers> findFirstByRole(Role role);

    @Query(value = "select role from app_user where id = :userId for share", nativeQuery = true)
    Optional<String> lockRoleForShelterRegistration(@Param("userId") UUID userId);

    @Query("""
            select new com.mani.sheltertrust.dto.response.CoordinatorOption(account.id, account.displayName)
            from AppUsers account
            where account.role = :role
                and not exists (select 1 from Shelter shelter where shelter.coordinator.id = account.id)
            order by lower(account.displayName), account.id
            """)
    List<CoordinatorOption> findUnassignedCoordinators(@Param("role") Role role);

    @Query("select account.role from AppUsers account where account.id = :userId")
    Optional<Role> findCurrentRole(@Param("userId") UUID userId);

    @Query(value = """
            select * from app_user where lower(email collate "C") = :email
            """, nativeQuery = true)
    Optional<AppUsers> findByNormalizedEmail(@Param("email") String email);
}
