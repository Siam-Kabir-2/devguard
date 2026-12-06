package com.devguard.project;

import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Page;

/** Shared collection shape: items, zero-based page, size and totalElements. */
public record PagedResponse<T>(List<T> items, int page, int size, long totalElements) {

	public static <S, T> PagedResponse<T> of(Page<S> page, Function<S, T> mapper) {
		return new PagedResponse<>(page.getContent().stream().map(mapper).toList(), page.getNumber(),
				page.getSize(), page.getTotalElements());
	}
}
