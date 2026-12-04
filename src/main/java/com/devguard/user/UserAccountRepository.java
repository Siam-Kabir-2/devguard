package com.devguard.user;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserAccountRepository extends JpaRepository<UserAccount, Long> {

	default Optional<UserAccount> lookupByEmail(String email) {
		return findByEmail(UserAccount.normalizeEmail(email));
	}

	Optional<UserAccount> findByEmail(String normalizedEmail);
}
