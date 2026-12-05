package com.devguard.pipeline;

import com.devguard.qualityscan.QualityProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(GitHubProperties.class)
class PipelineConfiguration {

	@Bean
	RepositorySnapshotProvider repositorySnapshotProvider(GitHubProperties properties,
			QualityProperties qualityProperties) {
		return new GitHubSnapshotProvider(properties, qualityProperties);
	}

	@Bean
	PipelineStatusProvider pipelineStatusProvider(GitHubProperties properties) {
		return new GitHubActionsAdapter(properties);
	}
}
