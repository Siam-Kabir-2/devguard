package com.devguard.user;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface RoleRepository extends JpaRepository<Role, Long> {

	Optional<Role> findByCode(RoleCode code);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from Role r where r.code = :code")
	Optional<Role> lockByCode(RoleCode code);
}
