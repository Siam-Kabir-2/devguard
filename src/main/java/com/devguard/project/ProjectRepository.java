package com.devguard.project;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProjectRepository extends JpaRepository<Project, Long> {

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

	/** Projects the user owns or has been granted as a reviewer. */
	@Query("""
			select p from Project p
			where p.archived = :archived
			  and (lower(p.displayName) like :pattern
			    or lower(p.repositoryOwner) like :pattern
			    or lower(p.repositoryName) like :pattern)
			  and (p.ownerId = :userId
			    or p.id in (select r.id.projectId from ProjectReviewer r where r.id.userId = :userId))
			""")
	Page<Project> searchVisibleTo(@Param("userId") Long userId, @Param("archived") boolean archived,
			@Param("pattern") String pattern, Pageable pageable);
}
