package com.devguard.securityscan.osv;

import com.devguard.securityscan.VulnerabilityFinding.Level;
import com.devguard.securityscan.VulnerabilityFinding.Severity;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import tools.jackson.databind.JsonNode;
import us.springett.cvss.Cvss;

final class OsvSeverity {

	private static final List<String> V3_BASE = List.of("AV:NALP", "AC:LH", "PR:NLH", "UI:NR", "S:UC",
			"C:NLH", "I:NLH", "A:NLH");
	private static final List<String> V4_BASE = List.of("AV:NALP", "AC:LH", "AT:NP", "PR:NLH", "UI:NPA",
			"VC:HLN", "VI:HLN", "VA:HLN", "SC:HLN", "SI:HLN", "SA:HLN");

	private OsvSeverity() {
	}

	static Severity map(List<JsonNode> matchingPackages, JsonNode advisory, String advisoryId) {
		List<JsonNode> candidates = Stream.concat(matchingPackages.stream(), Stream.of(advisory))
			.map(record -> record.path("severity")).filter(JsonNode::isArray)
			.flatMap(JsonNode::valueStream).filter(JsonNode::isObject).toList();
		Severity firstUnknown = null;
		for (JsonNode candidate : candidates) {
			Severity severity = vectorSeverity(candidate);
			if (severity.level() != Level.UNKNOWN) {
				return severity;
			}
			if (firstUnknown == null || firstUnknown.vector() == null) {
				firstUnknown = severity;
			}
		}
		if (advisoryId.startsWith("GHSA-")) {
			String label = OsvFindingMapper.text(advisory.path("database_specific"), "severity", 16);
			if (label != null) {
				Level level = switch (label.toUpperCase(Locale.ROOT)) {
					case "LOW" -> Level.LOW;
					case "MODERATE", "MEDIUM" -> Level.MEDIUM;
					case "HIGH" -> Level.HIGH;
					case "CRITICAL" -> Level.CRITICAL;
					default -> Level.UNKNOWN;
				};
				if (level != Level.UNKNOWN) {
					return new Severity(level, null, null, null, "GitHub Advisory Database");
				}
			}
		}
		return firstUnknown == null ? new Severity(Level.UNKNOWN, null, null, null, null) : firstUnknown;
	}

	private static Severity vectorSeverity(JsonNode node) {
		String type = OsvFindingMapper.text(node, "type", 32);
		String original = OsvFindingMapper.text(node, "score", 256);
		String source = OsvFindingMapper.text(node, "source", 256);
		if (source == null) {
			source = "OSV advisory";
		}
		String version = version(type, original);
		if (version != null && !version.equals("2.0")) {
			String base = baseVector(original, version);
			if (base != null) {
				try {
					Cvss cvss = Cvss.fromVector(base);
					double score = cvss.calculateScore().getBaseScore();
					if (Double.isFinite(score) && score >= 0 && score <= 10) {
						return new Severity(level(score), score, version, original, source);
					}
				}
				catch (IllegalArgumentException ex) {
					// Only a score accepted by the calculator is used.
				}
			}
		}
		return new Severity(Level.UNKNOWN, null, version, original, source);
	}

	private static String version(String type, String vector) {
		if ("CVSS_V2".equals(type)) {
			return "2.0";
		}
		if (vector != null && "CVSS_V3".equals(type)) {
			if (vector.startsWith("CVSS:3.0/")) {
				return "3.0";
			}
			if (vector.startsWith("CVSS:3.1/")) {
				return "3.1";
			}
		}
		return vector != null && "CVSS_V4".equals(type) && vector.startsWith("CVSS:4.0/") ? "4.0" : null;
	}

	private static String baseVector(String vector, String version) {
		Map<String, String> metrics = new HashMap<>();
		List<String> base = version.equals("4.0") ? V4_BASE : V3_BASE;
		String[] parts = vector.split("/", -1);
		if (parts.length != base.size() + 1) {
			return null;
		}
		for (int index = 1; index < parts.length; index++) {
			String[] metric = parts[index].split(":", -1);
			if (metric.length != 2 || metric[1].length() != 1 || metrics.putIfAbsent(metric[0], metric[1]) != null) {
				return null;
			}
		}
		StringBuilder canonical = new StringBuilder(parts[0]);
		for (String spec : base) {
			int split = spec.indexOf(':');
			String name = spec.substring(0, split);
			String value = metrics.get(name);
			if (value == null || !spec.substring(split + 1).contains(value)) {
				return null;
			}
			canonical.append('/').append(name).append(':').append(value);
		}
		String ordered = canonical.toString();
		return !version.equals("4.0") || ordered.equals(vector) ? ordered : null;
	}

	private static Level level(double score) {
		if (score >= 9) {
			return Level.CRITICAL;
		}
		if (score >= 7) {
			return Level.HIGH;
		}
		if (score >= 4) {
			return Level.MEDIUM;
		}
		return score > 0 ? Level.LOW : Level.NONE;
	}
}
