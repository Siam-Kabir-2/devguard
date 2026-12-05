package com.devguard.reportview;

import java.util.List;

public record ScanPage(List<AnalysisSummary> items, int page, int size, long totalElements) {

	public ScanPage {
		items = items == null ? List.of() : List.copyOf(items);
		page = Math.max(page, 0);
		size = Math.max(size, 1);
	}

	public static ScanPage empty(int page, int size) {
		return new ScanPage(List.of(), page, size, 0);
	}

	public int getTotalPages() {
		return (int) ((totalElements + size - 1) / size);
	}
}
