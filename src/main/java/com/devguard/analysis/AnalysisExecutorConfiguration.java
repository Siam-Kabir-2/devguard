package com.devguard.analysis;

import com.devguard.config.ConditionalOnPersistence;
import java.util.concurrent.ThreadPoolExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration(proxyBeanMethods = false)
@Profile("!starter")
@ConditionalOnPersistence
class AnalysisExecutorConfiguration {

	private static final Logger log = LoggerFactory.getLogger(AnalysisExecutorConfiguration.class);

	@Bean(name = "analysisTaskExecutor")
	TaskExecutor analysisTaskExecutor() {
		ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
		executor.setCorePoolSize(1);
		executor.setMaxPoolSize(2);
		executor.setQueueCapacity(8);
		executor.setThreadNamePrefix("devguard-scan-");
		executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
		executor.setWaitForTasksToCompleteOnShutdown(false);
		executor.initialize();
		return executor;
	}

	@EventListener(ApplicationReadyEvent.class)
	void recoverStaleRuns(ApplicationReadyEvent event) {
		AnalysisPersistenceService persistence = event.getApplicationContext()
				.getBean(AnalysisPersistenceService.class);
		int recovered = persistence.recoverStaleRuns();
		if (recovered > 0) {
			log.info("Marked {} interrupted analysis run(s) as FAILED after startup.", recovered);
		}
	}
}
