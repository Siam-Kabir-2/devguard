package com.devguard.report;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReleaseGateResultRepository extends JpaRepository<ReleaseGateResultEntity, Long> {

	List<ReleaseGateResultEntity> findByReleaseReportIdOrderByGateOrderAsc(Long releaseReportId);
}
