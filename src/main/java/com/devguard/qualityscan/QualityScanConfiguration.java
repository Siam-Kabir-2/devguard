package com.devguard.qualityscan;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ QualityProperties.class, QualityWorkerLimits.class })
class QualityScanConfiguration {
}
