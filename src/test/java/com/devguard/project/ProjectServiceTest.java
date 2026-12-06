package com.devguard.project;

import static com.devguard.project.ProjectFixtures.NOW;
import static com.devguard.project.ProjectFixtures.archivedProject;
import static com.devguard.project.ProjectFixtures.project;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
class ProjectServiceTest {

	private static final ProjectActor ADMIN = new ProjectActor(1, Set.of("ADMIN"));

	private static final ProjectActor SELLER = new ProjectActor(7, Set.of("SELLER"));

	private static final ProjectActor OTHER_SELLER = new ProjectActor(8, Set.of("SELLER"));

	private static final ProjectActor BUYER = new ProjectActor(9, Set.of("BUYER"));

	@Mock
	private ProjectRepository projects;

	@Mock
	private ProjectReviewerRepository reviewers;

	private ProjectService service;

	@BeforeEach
	void setUp() {
		service = new ProjectService(projects, reviewers, Clock.fixed(NOW, ZoneOffset.UTC));
	}

	@Test
	void sellerCreatesProjectWithCanonicalRepository() {
		given(projects.saveAndFlush(any(Project.class))).willAnswer(call -> call.getArgument(0));

		Project created = service.create(SELLER, " https://github.com/Acme/Shop.git ", "Shop", "  Storefront  ");

		assertThat(created.getOwnerId()).isEqualTo(7L);
		assertThat(created.getRepositoryUrl()).isEqualTo("https://github.com/acme/shop");
		assertThat(created.getDisplayName()).isEqualTo("Shop");
		assertThat(created.getDescription()).isEqualTo("Storefront");
		assertThat(created.getCreatedAt()).isEqualTo(NOW);
	}

	@Test
	void createDefaultsDisplayNameToRepositoryName() {
		given(projects.saveAndFlush(any(Project.class))).willAnswer(call -> call.getArgument(0));

		Project created = service.create(SELLER, "https://github.com/acme/shop", "  ", null);

		assertThat(created.getDisplayName()).isEqualTo("acme/shop");
		assertThat(created.getDescription()).isNull();
	}

	@Test
	void reviewerRoleCannotCreateProjects() {
		assertThatThrownBy(() -> service.create(BUYER, "https://github.com/acme/shop", null, null))
			.isInstanceOf(ProjectAccessDeniedException.class);
		verify(projects, never()).saveAndFlush(any());
	}

	@Test
	void createRejectsInvalidRepositoryUrl() {
		assertThatThrownBy(() -> service.create(SELLER, "https://example.com/acme/shop", null, null))
			.isInstanceOf(InvalidRepositoryUrlException.class);
	}

	@Test
	void createRejectsDuplicateRepositoryForSameOwner() {
		given(projects.existsByOwnerIdAndRepositoryOwnerAndRepositoryName(7L, "acme", "shop")).willReturn(true);

		assertThatThrownBy(() -> service.create(SELLER, "https://github.com/acme/shop", null, null))
			.isInstanceOf(DuplicateProjectException.class);
	}

	@Test
	void createMapsConcurrentDuplicateToConflict() {
		given(projects.saveAndFlush(any(Project.class))).willThrow(new DataIntegrityViolationException("unique"));

		assertThatThrownBy(() -> service.create(SELLER, "https://github.com/acme/shop", null, null))
			.isInstanceOf(DuplicateProjectException.class);
	}

	@Test
	void projectOfAnotherSellerIsHidden() {
		given(projects.findById(5L)).willReturn(Optional.of(project(5, 7, "Shop")));

		assertThatThrownBy(() -> service.get(OTHER_SELLER, 5))
			.isInstanceOf(ProjectNotFoundException.class);
	}

	@Test
	void grantedReviewerCanReadProject() {
		given(projects.findById(5L)).willReturn(Optional.of(project(5, 7, "Shop")));
		given(reviewers.existsById(new ProjectReviewerId(5L, 9L))).willReturn(true);

		assertThat(service.get(BUYER, 5).getId()).isEqualTo(5L);
	}

	@Test
	void adminCanReadAnyProject() {
		given(projects.findById(5L)).willReturn(Optional.of(project(5, 7, "Shop")));

		assertThat(service.get(ADMIN, 5).getId()).isEqualTo(5L);
	}

	@Test
	void missingProjectIsNotFound() {
		given(projects.findById(404L)).willReturn(Optional.empty());

		assertThatThrownBy(() -> service.get(ADMIN, 404))
			.isInstanceOf(ProjectNotFoundException.class);
	}

	@Test
	void reviewerCannotUpdateVisibleProject() {
		given(projects.findById(5L)).willReturn(Optional.of(project(5, 7, "Shop")));
		given(reviewers.existsById(new ProjectReviewerId(5L, 9L))).willReturn(true);

		assertThatThrownBy(() -> service.update(BUYER, 5, "New", null))
			.isInstanceOf(ProjectAccessDeniedException.class);
	}

	@Test
	void ownerUpdatesNameAndClearsDescription() {
		Project existing = project(5, 7, "Shop");
		existing.describe("Old", NOW);
		given(projects.findById(5L)).willReturn(Optional.of(existing));

		Project updated = service.update(SELLER, 5, " Storefront ", "");

		assertThat(updated.getDisplayName()).isEqualTo("Storefront");
		assertThat(updated.getDescription()).isNull();
	}

	@Test
	void updateWithNullFieldsChangesNothing() {
		Project existing = project(5, 7, "Shop");
		given(projects.findById(5L)).willReturn(Optional.of(existing));

		Project updated = service.update(SELLER, 5, null, null);

		assertThat(updated.getDisplayName()).isEqualTo("Shop");
	}

	@Test
	void archivedProjectCannotBeUpdated() {
		given(projects.findById(5L)).willReturn(Optional.of(archivedProject(5, 7, "Shop")));

		assertThatThrownBy(() -> service.update(SELLER, 5, "New", null))
			.isInstanceOf(ProjectArchivedException.class);
	}

	@Test
	void ownerArchivesProjectAndRepeatIsHarmless() {
		Project existing = project(5, 7, "Shop");
		given(projects.findById(5L)).willReturn(Optional.of(existing));

		service.archive(SELLER, 5);
		service.archive(SELLER, 5);

		assertThat(existing.isArchived()).isTrue();
	}

	@Test
	void administratorListsEveryProject() {
		Page<Project> page = new PageImpl<>(List.of(project(5, 7, "Shop")));
		given(projects.searchAll(eq(false), eq("%shop%"), any(Pageable.class))).willReturn(page);

		Page<Project> result = service.list(ADMIN, "  SHOP ", false, 0, 10);

		assertThat(result.getTotalElements()).isEqualTo(1);
		verify(projects, never()).searchVisibleTo(any(), anyBoolean(), anyBoolean(), any(), any());
	}

	@Test
	void sellerListIsLimitedToVisibleProjectsAndPageSizeIsCapped() {
		given(projects.searchVisibleTo(eq(7L), eq(true), eq(false), eq("%ab%"), any(Pageable.class)))
			.willReturn(new PageImpl<>(List.of()));

		service.list(SELLER, "a%b_", false, -3, 500);

		ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
		verify(projects).searchVisibleTo(eq(7L), eq(true), eq(false), eq("%ab%"), pageable.capture());
		assertThat(pageable.getValue().getPageSize()).isEqualTo(ProjectService.MAX_PAGE_SIZE);
		assertThat(pageable.getValue().getPageNumber()).isZero();
	}

	@Test
	void ownerResolvesManageAccessAndReviewerDoesNot() {
		given(projects.findById(5L)).willReturn(Optional.of(project(5, 7, "Shop")));
		given(reviewers.existsById(new ProjectReviewerId(5L, 9L))).willReturn(true);

		assertThat(service.resolveAccess(SELLER, 5).canManage()).isTrue();
		assertThat(service.resolveAccess(BUYER, 5).canManage()).isFalse();
	}

	@Test
	void onlyManagersGrantReviewers() {
		given(projects.findById(5L)).willReturn(Optional.of(project(5, 7, "Shop")));

		assertThatThrownBy(() -> service.grantReviewer(OTHER_SELLER, 5, 9))
			.isInstanceOf(ProjectNotFoundException.class);
		verify(reviewers, never()).saveAndFlush(any());
	}

	@Test
	void grantSavesReviewerOnce() {
		given(projects.findById(5L)).willReturn(Optional.of(project(5, 7, "Shop")));

		service.grantReviewer(SELLER, 5, 9);

		verify(reviewers).saveAndFlush(any(ProjectReviewer.class));
	}

	@Test
	void grantForUnknownUserIsReviewerNotFound() {
		given(projects.findById(5L)).willReturn(Optional.of(project(5, 7, "Shop")));
		given(reviewers.saveAndFlush(any(ProjectReviewer.class))).willThrow(new DataIntegrityViolationException("fk"));

		assertThatThrownBy(() -> service.grantReviewer(SELLER, 5, 999))
			.isInstanceOf(ReviewerNotFoundException.class);
	}

	@Test
	void revokeRemovesReviewer() {
		given(projects.findById(5L)).willReturn(Optional.of(project(5, 7, "Shop")));

		service.revokeReviewer(SELLER, 5, 9);

		verify(reviewers).deleteById(new ProjectReviewerId(5L, 9L));
	}
}
