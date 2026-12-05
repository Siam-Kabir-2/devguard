package com.devguard.reportview;

/**
 * How trustworthy a scanner's section is. Only COMPLETE may say "no findings". UNAVAILABLE means the
 * scanner did not produce a result and must never be shown as zero.
 */
public enum EvidenceState {
	COMPLETE,
	PARTIAL,
	UNAVAILABLE
}
