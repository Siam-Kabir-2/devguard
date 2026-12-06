package com.devguard.analysis;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PipelineRunRepository extends JpaRepository<PipelineRunEntity, Long> {

	List<PipelineRunEntity> findByScanResultIdOrderByIdAsc(Long scanResultId);

	Page<PipelineRunEntity> findByScanResultIdOrderByIdAsc(Long scanResultId, Pageable pageable);
}
