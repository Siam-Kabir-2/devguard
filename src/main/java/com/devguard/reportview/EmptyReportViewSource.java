package com.devguard.reportview;

import com.devguard.project.Project;
import com.devguard.project.ProjectAccess;
import com.devguard.project.ProjectActor;
import com.devguard.project.ProjectNotFoundException;
import com.devguard.project.ProjectService;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Default source until scans exist: it reports no analyses and never invents data. For a visible
 * project it still lets the history page open, with an honest "no scans yet" state.
 *
 * <p>When the real source is added, mark it {@code @Primary} (or delete this class).
 */
@Component
@Profile("!fixtures")
public class EmptyReportViewSource implements ReportViewSource {

	private final ObjectProvider<ProjectService> projects;

	public EmptyReportViewSource(ObjectProvider<ProjectService> projects) {
		this.projects = projects;
	}

	@Override
	public Optional<ReportView> findReport(ProjectActor actor, long analysisId) {
		return Optional.empty();
	}

	@Override
	public Optional<ProjectScans> findProjectScans(ProjectActor actor, long projectId, int page, int size) {
		ProjectService service = projects.getIfAvailable();
		if (service == null) {
			return Optional.empty();
		}
		try {
			Project project = service.get(actor, projectId);
			ProjectAccess access = service.resolveAccess(actor, projectId);
			return Optional.of(new ProjectScans(project.getId(), project.getDisplayName(), project.isArchived(),
					access.canManage() && !project.isArchived(), ScanPage.empty(page, size)));
		}
		catch (ProjectNotFoundException ex) {
			return Optional.empty();
		}
	}

	@Override
	public List<AnalysisSummary> recentAnalyses(ProjectActor actor, int limit) {
		return List.of();
	}
}
