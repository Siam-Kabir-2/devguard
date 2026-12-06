package com.devguard.analysis;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ScanResultRepository extends JpaRepository<ScanResultEntity, Long> {

	List<ScanResultEntity> findByAnalysisRunIdOrderByIdAsc(Long analysisRunId);

	List<ScanResultEntity> findByAnalysisRunIdInAndScanTypeIn(List<Long> analysisRunIds, List<ScanType> scanTypes);
}
