package com.devguard.project;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ProjectReviewerRepository extends JpaRepository<ProjectReviewer, ProjectReviewerId> {
}
