package com.devguard.analysis;

import com.devguard.securityscan.DependencyScanner;
import com.devguard.securityscan.MavenPomDependencyReader;
import com.devguard.securityscan.osv.OsvHttpAdapter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class AnalysisConfiguration {

	@Bean
	@ConditionalOnMissingBean
	DependencyScanner dependencyScanner() {
		return new DependencyScanner(new MavenPomDependencyReader(), new OsvHttpAdapter());
	}
}
