package com.devguard.analysis;

import com.devguard.reportview.ScanStatus;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AnalysisRunRepository extends JpaRepository<AnalysisRun, Long> {

	Page<AnalysisRun> findByProjectIdOrderByRequestedAtDescIdDesc(Long projectId, Pageable pageable);

	List<AnalysisRun> findByProjectIdInOrderByRequestedAtDescIdDesc(Collection<Long> projectIds, Pageable pageable);

	Page<AnalysisRun> findByOrderByRequestedAtDescIdDesc(Pageable pageable);

	List<AnalysisRun> findByStatusIn(Collection<ScanStatus> statuses);

	boolean existsByProjectIdAndStatusIn(Long projectId, Collection<ScanStatus> statuses);
}
