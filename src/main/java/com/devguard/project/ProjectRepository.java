package com.devguard.project;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProjectRepository extends JpaRepository<Project, Long> {

	/** Visibility for a non-admin actor, shared by project and scan-list queries using alias {@code p}. */
	String ACTOR_VISIBILITY = """
			((:includeOwned = true and p.ownerId = :userId)
			  or exists (select 1 from ProjectReviewer r where r.id.projectId = p.id and r.id.userId = :userId))
			""";

	boolean existsByOwnerIdAndRepositoryOwnerAndRepositoryName(Long ownerId, String repositoryOwner,
			String repositoryName);

	/** All projects (administrators). {@code pattern} is a lower-case LIKE pattern. */
	@Query("""
			select p from Project p
			where p.archived = :archived
			  and (lower(p.displayName) like :pattern
			    or lower(p.repositoryOwner) like :pattern
			    or lower(p.repositoryName) like :pattern)
			""")
	Page<Project> searchAll(@Param("archived") boolean archived, @Param("pattern") String pattern,
			Pageable pageable);

	/** Projects the actor can see through SELLER ownership or an explicit reviewer grant. */
	@Query("""
			select p from Project p
			where p.archived = :archived
			  and (lower(p.displayName) like :pattern
			    or lower(p.repositoryOwner) like :pattern
			    or lower(p.repositoryName) like :pattern)
			  and
			""" + ACTOR_VISIBILITY)
	Page<Project> searchVisibleTo(@Param("userId") Long userId, @Param("includeOwned") boolean includeOwned,
			@Param("archived") boolean archived, @Param("pattern") String pattern, Pageable pageable);
}
