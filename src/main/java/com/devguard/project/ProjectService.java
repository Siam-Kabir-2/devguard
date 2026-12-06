package com.devguard.project;

import java.time.Clock;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Project use cases shared by the web pages and the REST API.
 *
 * <p>Visibility: ADMIN sees every project, a SELLER sees owned projects, and a reviewer sees projects
 * they were granted. A project hidden from the actor is reported as not found (404); a visible
 * project the actor may not change is reported as forbidden (403). Projects are never deleted.
 * "Delete" archives them so scan history stays intact.
 */
@Service
@Profile("!starter")
public class ProjectService {

	public static final int MAX_PAGE_SIZE = 50;

	private static final int MAX_QUERY_LENGTH = 100;

	private final ProjectRepository projects;

	private final ProjectReviewerRepository reviewers;

	private final Clock clock;

	@Autowired
	public ProjectService(ProjectRepository projects, ProjectReviewerRepository reviewers) {
		this(projects, reviewers, Clock.systemUTC());
	}

	ProjectService(ProjectRepository projects, ProjectReviewerRepository reviewers, Clock clock) {
		this.projects = projects;
		this.reviewers = reviewers;
		this.clock = clock;
	}

	@Transactional
	public Project create(ProjectActor actor, String repositoryUrl, String displayName, String description) {
		if (!actor.canCreateProjects()) {
			throw new ProjectAccessDeniedException();
		}
		GitHubRepository repository = RepositoryUrlParser.parse(repositoryUrl);
		if (projects.existsByOwnerIdAndRepositoryOwnerAndRepositoryName(actor.userId(), repository.owner(),
				repository.name())) {
			throw new DuplicateProjectException();
		}
		String name = blankToNull(displayName);
		Project project = new Project(actor.userId(), repository, name != null ? name : repository.fullName(),
				blankToNull(description), clock.instant());
		try {
			return projects.saveAndFlush(project);
		}
		catch (DataIntegrityViolationException ex) {
			throw new DuplicateProjectException();
		}
	}

	@Transactional(readOnly = true, noRollbackFor = ProjectNotFoundException.class)
	public Project get(ProjectActor actor, long id) {
		Project project = find(id);
		if (!canRead(actor, project)) {
			throw new ProjectNotFoundException();
		}
		return project;
	}

	@Transactional(readOnly = true)
	public Page<Project> list(ProjectActor actor, String query, boolean archived, int page, int size) {
		int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
		Pageable pageable = PageRequest.of(Math.max(page, 0), safeSize,
				Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
		String pattern = "%" + sanitize(query) + "%";
		if (actor.isAdmin()) {
			return projects.searchAll(archived, pattern, pageable);
		}
		return projects.searchVisibleTo(actor.userId(), actor.canCreateProjects(), archived, pattern, pageable);
	}

	/** Changes the display name and/or description. A {@code null} argument leaves that field unchanged. */
	@Transactional
	public Project update(ProjectActor actor, long id, String displayName, String description) {
		Project project = manageable(actor, id);
		if (project.isArchived()) {
			throw new ProjectArchivedException();
		}
		String name = blankToNull(displayName);
		if (name != null) {
			project.rename(name, clock.instant());
		}
		if (description != null) {
			project.describe(blankToNull(description), clock.instant());
		}
		return project;
	}

	@Transactional
	public void archive(ProjectActor actor, long id) {
		Project project = manageable(actor, id);
		if (!project.isArchived()) {
			project.archive(clock.instant());
		}
	}

	@Transactional(readOnly = true, noRollbackFor = ProjectNotFoundException.class)
	public ProjectAccess resolveAccess(ProjectActor actor, long id) {
		Project project = get(actor, id);
		return new ProjectAccess(project.getId(), project.getOwnerId(), project.getRepositoryUrl(),
				project.isArchived(), canManage(actor, project));
	}

	@Transactional
	public void grantReviewer(ProjectActor actor, long projectId, long reviewerUserId) {
		manageable(actor, projectId);
		ProjectReviewerId id = new ProjectReviewerId(projectId, reviewerUserId);
		if (reviewers.existsById(id)) {
			return;
		}
		try {
			reviewers.saveAndFlush(new ProjectReviewer(id, clock.instant()));
		}
		catch (DataIntegrityViolationException ex) {
			throw new ReviewerNotFoundException();
		}
	}

	@Transactional
	public void revokeReviewer(ProjectActor actor, long projectId, long reviewerUserId) {
		manageable(actor, projectId);
		reviewers.deleteById(new ProjectReviewerId(projectId, reviewerUserId));
	}

	private Project manageable(ProjectActor actor, long id) {
		Project project = get(actor, id);
		if (!canManage(actor, project)) {
			throw new ProjectAccessDeniedException();
		}
		return project;
	}

	private Project find(long id) {
		return projects.findById(id).orElseThrow(ProjectNotFoundException::new);
	}

	private boolean canManage(ProjectActor actor, Project project) {
		return actor.isAdmin() || (actor.canCreateProjects() && project.getOwnerId() == actor.userId());
	}

	private boolean canRead(ProjectActor actor, Project project) {
		return canManage(actor, project)
				|| reviewers.existsById(new ProjectReviewerId(project.getId(), actor.userId()));
	}

	private static String blankToNull(String value) {
		if (value == null) {
			return null;
		}
		String trimmed = value.trim();
		return trimmed.isEmpty() ? null : trimmed;
	}

	private static String sanitize(String query) {
		if (query == null) {
			return "";
		}
		String cleaned = query.trim().toLowerCase(Locale.ROOT)
			.replace("%", "")
			.replace("_", "")
			.replace("\\", "");
		return cleaned.length() > MAX_QUERY_LENGTH ? cleaned.substring(0, MAX_QUERY_LENGTH) : cleaned;
	}
}
