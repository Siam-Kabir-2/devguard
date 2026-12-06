package com.devguard.reportview;

import com.devguard.project.ProjectActor;
import java.util.List;
import java.util.Optional;

/**
 * Read-only data for the report screens. The analysis owner (#9) provides the real implementation
 * and must check project access for every call: a report or project the actor may not see is returned
 * as {@link Optional#empty()}, which the UI shows as "not found".
 */
public interface ReportViewSource {

	Optional<ReportView> findReport(ProjectActor actor, long analysisId);

	/** Scan history of one project, or empty if the project does not exist or is not visible. */
	Optional<ProjectScans> findProjectScans(ProjectActor actor, long projectId, int page, int size);

	/** The actor's most recent scans across visible projects, newest first. */
	List<AnalysisSummary> recentAnalyses(ProjectActor actor, int limit);

	/** True only for the sample source, so pages can label their data as sample data. */
	default boolean sampleData() {
		return false;
	}
}
