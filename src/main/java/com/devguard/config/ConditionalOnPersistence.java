package com.devguard.config;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.context.annotation.Conditional;

/**
 * Enables JPA-backed components only when DataSource auto-configuration is active (i.e. not
 * excluded in DB-less MockMvc slice tests).
 */
@Target({ ElementType.TYPE, ElementType.METHOD })
@Retention(RetentionPolicy.RUNTIME)
@Conditional(PersistenceCondition.class)
public @interface ConditionalOnPersistence {
}
