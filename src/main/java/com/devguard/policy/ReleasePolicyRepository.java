package com.devguard.policy;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ReleasePolicyRepository extends JpaRepository<ReleasePolicy, Long> {

	Page<ReleasePolicy> findByActiveTrue(Pageable pageable);

	Optional<ReleasePolicy> findByDefaultPolicyTrue();

	Optional<ReleasePolicy> findFirstByActiveTrueOrderByIdAsc();

	Optional<ReleasePolicy> findFirstByNameIgnoreCaseAndActiveTrueOrderByVersionDescIdDesc(String name);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT p FROM ReleasePolicy p WHERE p.id = :id")
	Optional<ReleasePolicy> findByIdForUpdate(long id);

	boolean existsByNameIgnoreCaseAndActiveTrue(String name);

	@Query("SELECT COALESCE(MAX(p.version), 0) FROM ReleasePolicy p WHERE LOWER(p.name) = LOWER(:name)")
	int findMaxVersionForName(String name);

	List<ReleasePolicy> findByNameIgnoreCaseOrderByVersionDesc(String name);
}
