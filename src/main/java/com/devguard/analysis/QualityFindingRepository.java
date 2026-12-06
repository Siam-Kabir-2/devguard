package com.devguard.analysis;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface QualityFindingRepository extends JpaRepository<QualityFindingEntity, Long> {

	List<QualityFindingEntity> findByScanResultIdOrderByPriorityAscIdAsc(Long scanResultId);

	Page<QualityFindingEntity> findByScanResultIdOrderByPriorityAscIdAsc(Long scanResultId, Pageable pageable);
}
