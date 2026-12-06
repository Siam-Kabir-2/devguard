package com.devguard.user;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {

	default Optional<UserAccount> lookupByEmail(String email) {
		return findByEmail(UserAccount.normalizeEmail(email));
	}

	@EntityGraph(attributePaths = "roles")
	Optional<UserAccount> findByEmail(String normalizedEmail);

	boolean existsByEmail(String normalizedEmail);

	@Query("""
			select u.updatedAt as revision, r.code as code
			from UserAccount u join u.roles r where u.id = :id and u.enabled = true
			""")
	List<EnabledGrant> findEnabledGrants(long id);

	boolean existsByIdAndEnabledTrueAndRolesCode(long id, RoleCode code);

	@Query("select count(u) from UserAccount u join u.roles r where u.enabled = true and r.code = :code")
	long countEnabledWithRole(RoleCode code);

	interface EnabledGrant {

		Instant getRevision();

		RoleCode getCode();
	}
}
