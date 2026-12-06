package com.devguard.securityscan.osv;

import com.devguard.securityscan.MavenCoordinate;
import com.devguard.securityscan.VulnerabilityFinding;
import com.devguard.securityscan.VulnerabilityFinding.AffectedRange;
import com.devguard.securityscan.VulnerabilityFinding.RangeEvent;
import com.devguard.securityscan.VulnerabilityFinding.Reference;
import com.devguard.securityscan.VulnerabilityProvider.Problem;
import com.devguard.securityscan.osv.OsvHttpTransport.LookupException;
import java.net.URI;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

final class OsvFindingMapper {

	private static final Pattern ADVISORY_ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");
	private static final Set<String> RANGE_TYPES = Set.of("ECOSYSTEM", "SEMVER", "GIT");
	private static final Set<String> EVENT_TYPES = Set.of("introduced", "fixed", "last_affected", "limit");

	private OsvFindingMapper() {
	}

	static String advisoryId(JsonNode node) throws LookupException {
		String id = text(node, "id", 128);
		if (id == null || !ADVISORY_ID.matcher(id).matches()) {
			throw invalidResponse();
		}
		return id;
	}

	static boolean isWithdrawn(JsonNode detail, String expectedId) throws LookupException {
		if (!expectedId.equals(advisoryId(detail))) {
			throw invalidResponse();
		}
		if (!detail.has("withdrawn")) {
			return false;
		}
		timestamp(detail, "withdrawn");
		return true;
	}

	static Instant modified(JsonNode node) throws LookupException {
		return node.has("modified") ? timestamp(node, "modified") : null;
	}

	private static Instant timestamp(JsonNode node, String field) throws LookupException {
		String value = text(node, field, 64);
		if (value == null) {
			throw invalidResponse();
		}
		try {
			return Instant.parse(value);
		}
		catch (DateTimeParseException ex) {
			throw invalidResponse();
		}
	}

	static VulnerabilityFinding finding(MavenCoordinate coordinate, String id, JsonNode advisory) throws LookupException {
		JsonNode affected = advisory.path("affected");
		if (!affected.isArray()) {
			throw invalidResponse();
		}
		List<JsonNode> packages = affected.valueStream()
			.filter(item -> "Maven".equals(text(item.path("package"), "ecosystem", 32))
					&& coordinate.packageName().equals(text(item.path("package"), "name", 257)))
			.toList();
		if (packages.isEmpty()) {
			throw invalidResponse();
		}
		Set<String> versions = new LinkedHashSet<>();
		Set<AffectedRange> ranges = new LinkedHashSet<>();
		for (JsonNode entry : packages) {
			versions.addAll(strings(entry.path("versions"), 128, 512));
			JsonNode entries = entry.path("ranges");
			if (entries.isArray()) {
				entries.valueStream().limit(64).map(OsvFindingMapper::range).filter(Objects::nonNull).forEach(ranges::add);
			}
		}
		List<AffectedRange> boundedRanges = ranges.stream().limit(64).toList();
		List<String> fixed = boundedRanges.stream().filter(range -> !"GIT".equals(range.type()))
			.flatMap(range -> range.events().stream()).filter(event -> "fixed".equals(event.kind()))
			.map(RangeEvent::version).distinct().limit(128).toList();
		List<String> aliases = strings(advisory.path("aliases"), 128, 64).stream()
			.filter(alias -> !id.equals(alias) && ADVISORY_ID.matcher(alias).matches()).toList();
		JsonNode referenceNodes = advisory.path("references");
		List<Reference> references = referenceNodes.isArray()
				? referenceNodes.valueStream().map(OsvFindingMapper::reference).filter(Objects::nonNull).distinct()
					.limit(32).toList()
				: List.of();
		String summary = text(advisory, "summary", 512);
		return new VulnerabilityFinding(coordinate, id, aliases, summary, OsvSeverity.map(packages, advisory, id),
				versions.stream().limit(512).toList(), boundedRanges, fixed, references);
	}

	private static AffectedRange range(JsonNode node) {
		String type = text(node, "type", 16);
		if (type == null || !RANGE_TYPES.contains(type) || !node.path("events").isArray()) {
			return null;
		}
		List<RangeEvent> events = new ArrayList<>();
		for (JsonNode event : node.path("events").valueStream().limit(128).toList()) {
			if (!event.isObject() || event.size() != 1) {
				continue;
			}
			String kind = event.propertyNames().iterator().next();
			String version = text(event, kind, 128);
			if (EVENT_TYPES.contains(kind) && version != null) {
				events.add(new RangeEvent(kind, version));
			}
		}
		return new AffectedRange(type, events);
	}

	private static Reference reference(JsonNode node) {
		String url = text(node, "url", 2048);
		String type = text(node, "type", 32);
		if (url == null || type == null) {
			return null;
		}
		try {
			URI uri = URI.create(url);
			return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null
					? new Reference(type, uri) : null;
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}

	private static List<String> strings(JsonNode node, int maxLength, int limit) {
		return node.isArray() ? node.valueStream().map(value -> boundedText(value, maxLength))
				.filter(Objects::nonNull).distinct().limit(limit).toList() : List.of();
	}

	static String text(JsonNode node, String field, int maxLength) {
		return boundedText(node.path(field), maxLength);
	}

	private static String boundedText(JsonNode value, int maxLength) {
		if (!value.isString()) {
			return null;
		}
		String text = value.stringValue();
		return !text.isBlank() && text.length() <= maxLength && text.codePoints().noneMatch(Character::isISOControl)
				? text : null;
	}

	private static LookupException invalidResponse() {
		return new LookupException(Problem.OSV_INVALID_RESPONSE);
	}
}
