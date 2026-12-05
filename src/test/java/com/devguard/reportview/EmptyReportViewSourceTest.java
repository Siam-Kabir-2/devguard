package com.devguard.reportview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import com.devguard.project.ProjectAccess;
import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectFixtures;
import com.devguard.project.ProjectNotFoundException;
import com.devguard.project.ProjectService;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

@ExtendWith(MockitoExtension.class)
class EmptyReportViewSourceTest {

	private static final ProjectActor SELLER = new ProjectActor(7, Set.of("SELLER"));

	@Mock
	private ObjectProvider<ProjectService> provider;

	@Mock
	private ProjectService service;

	@Test
	void neverInventsReportsOrRecentScans() {
		EmptyReportViewSource source = new EmptyReportViewSource(provider);

		assertThat(source.findReport(SELLER, 1)).isEmpty();
		assertThat(source.recentAnalyses(SELLER, 5)).isEmpty();
		assertThat(source.sampleData()).isFalse();
	}

	@Test
	void visibleProjectGetsAnEmptyHistoryWithManagePermission() {
		given(provider.getIfAvailable()).willReturn(service);
		given(service.get(SELLER, 5)).willReturn(ProjectFixtures.project(5, 7, "Shop"));
		given(service.resolveAccess(SELLER, 5))
			.willReturn(new ProjectAccess(5, 7, "https://github.com/acme/shop", false, true));

		ProjectScans scans = new EmptyReportViewSource(provider).findProjectScans(SELLER, 5, 0, 10).orElseThrow();

		assertThat(scans.projectName()).isEqualTo("Shop");
		assertThat(scans.canStartScan()).isTrue();
		assertThat(scans.scans().items()).isEmpty();
		assertThat(scans.scans().totalElements()).isZero();
	}

	@Test
	void archivedProjectsCannotStartScans() {
		given(provider.getIfAvailable()).willReturn(service);
		given(service.get(SELLER, 5)).willReturn(ProjectFixtures.archivedProject(5, 7, "Shop"));
		given(service.resolveAccess(SELLER, 5))
			.willReturn(new ProjectAccess(5, 7, "https://github.com/acme/shop", true, true));

		ProjectScans scans = new EmptyReportViewSource(provider).findProjectScans(SELLER, 5, 0, 10).orElseThrow();

		assertThat(scans.archived()).isTrue();
		assertThat(scans.canStartScan()).isFalse();
	}

	@Test
	void hiddenProjectIsNotFound() {
		given(provider.getIfAvailable()).willReturn(service);
		given(service.get(SELLER, 9)).willThrow(new ProjectNotFoundException());

		assertThat(new EmptyReportViewSource(provider).findProjectScans(SELLER, 9, 0, 10)).isEmpty();
	}

	@Test
	void withoutProjectServiceThereIsNothingToShow() {
		given(provider.getIfAvailable()).willReturn(null);

		assertThat(new EmptyReportViewSource(provider).findProjectScans(SELLER, 5, 0, 10)).isEmpty();
	}
}
