package com.devguard.report;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReleaseReportRepository extends JpaRepository<ReleaseReportEntity, Long> {

	Optional<ReleaseReportEntity> findByAnalysisRunId(Long analysisRunId);

	List<ReleaseReportEntity> findByAnalysisRunIdIn(Collection<Long> analysisRunIds);
}
