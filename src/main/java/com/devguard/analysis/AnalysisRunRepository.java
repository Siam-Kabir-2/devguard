package com.devguard.analysis;

import com.devguard.project.ProjectRepository;
import com.devguard.reportview.ScanStatus;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AnalysisRunRepository extends JpaRepository<AnalysisRun, Long> {

	Page<AnalysisRun> findByProjectIdOrderByRequestedAtDescIdDesc(Long projectId, Pageable pageable);

	@Query("""
			select a as analysis, p.displayName as projectName
			from AnalysisRun a join Project p on p.id = a.projectId
			where (:admin = true or
			""" + ProjectRepository.ACTOR_VISIBILITY + """
			)
			order by a.requestedAt desc, a.id desc
			""")
	List<VisibleAnalysis> findRecentVisible(@Param("admin") boolean admin, @Param("userId") long userId,
			@Param("includeOwned") boolean includeOwned, Pageable pageable);

	List<AnalysisRun> findByStatusIn(Collection<ScanStatus> statuses);

	boolean existsByProjectIdAndStatusIn(Long projectId, Collection<ScanStatus> statuses);

	interface VisibleAnalysis {
		AnalysisRun getAnalysis();

		String getProjectName();
	}
}
