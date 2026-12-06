package com.devguard.config;

import java.util.Arrays;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/** Matches when {@code DataSourceAutoConfiguration} is not explicitly excluded in test properties. */
final class PersistenceCondition implements Condition {

	private static final String DATASOURCE_AUTO_CONFIG = "DataSourceAutoConfiguration";

	@Override
	public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
		String[] excludes = Binder.get(context.getEnvironment())
				.bind("spring.autoconfigure.exclude", String[].class)
				.orElse(new String[0]);
		if (Arrays.stream(excludes).anyMatch(entry -> entry != null && entry.contains(DATASOURCE_AUTO_CONFIG))) {
			return false;
		}
		String raw = context.getEnvironment().getProperty("spring.autoconfigure.exclude", "");
		return !raw.contains(DATASOURCE_AUTO_CONFIG);
	}
}
