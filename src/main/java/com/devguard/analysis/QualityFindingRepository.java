package com.devguard.analysis;

import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface QualityFindingRepository extends JpaRepository<QualityFindingEntity, Long> {

	List<QualityFindingEntity> findByScanResultIdOrderByPriorityAscIdAsc(Long scanResultId);

	Page<QualityFindingEntity> findByScanResultIdOrderByPriorityAscIdAsc(Long scanResultId, Pageable pageable);

	@Query("""
			select f.scanResultId as scanId, count(f) as retained,
			       sum(case when f.priority <= 2 then 1 else 0 end) as major
			from QualityFindingEntity f where f.scanResultId in :scanIds
			group by f.scanResultId
			""")
	List<FindingCounts> countRetainedByScan(@Param("scanIds") List<Long> scanIds);

	interface FindingCounts {
		long getScanId();

		long getRetained();

		long getMajor();
	}
}
