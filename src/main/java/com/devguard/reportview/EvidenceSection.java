package com.devguard.reportview;

import java.util.List;

/**
 * One scanner's evidence. {@code total} counts every finding even if {@code items} was cut short. An
 * UNAVAILABLE section never carries items or a count, so it cannot be read as "zero findings".
 */
public record EvidenceSection<T>(EvidenceState state, String message, int total, List<T> items) {

	public EvidenceSection {
		state = state == null ? EvidenceState.UNAVAILABLE : state;
		if (state == EvidenceState.UNAVAILABLE) {
			items = List.of();
			total = 0;
		}
		else {
			items = items == null ? List.of() : List.copyOf(items);
			total = Math.max(total, items.size());
		}
		message = message == null ? "" : message.trim();
		if (state != EvidenceState.COMPLETE && message.isEmpty()) {
			message = "No result was produced for this commit.";
		}
	}

	public static <T> EvidenceSection<T> unavailable(String message) {
		return new EvidenceSection<>(EvidenceState.UNAVAILABLE, message, 0, List.of());
	}

	public static <T> EvidenceSection<T> complete(List<T> items) {
		return new EvidenceSection<>(EvidenceState.COMPLETE, "", items.size(), items);
	}

	public static <T> EvidenceSection<T> partial(String message, List<T> items, int total) {
		return new EvidenceSection<>(EvidenceState.PARTIAL, message, total, items);
	}

	public boolean isComplete() {
		return state == EvidenceState.COMPLETE;
	}

	public boolean isPartial() {
		return state == EvidenceState.PARTIAL;
	}

	public boolean isUnavailable() {
		return state == EvidenceState.UNAVAILABLE;
	}

	public boolean isTruncated() {
		return total > items.size();
	}

	/** Text for the tab label: a count only when there is something trustworthy to count. */
	public String getCountLabel() {
		return switch (state) {
			case UNAVAILABLE -> "not evaluated";
			case PARTIAL -> total + ", partial";
			case COMPLETE -> String.valueOf(total);
		};
	}
}
