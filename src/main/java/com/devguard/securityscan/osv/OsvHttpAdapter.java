package com.devguard.securityscan.osv;

import com.devguard.securityscan.MavenCoordinate;
import com.devguard.securityscan.VulnerabilityFinding;
import com.devguard.securityscan.VulnerabilityProvider;
import com.devguard.securityscan.osv.OsvHttpTransport.Budget;
import com.devguard.securityscan.osv.OsvHttpTransport.LookupException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/** Translates OSV wire responses into dependency evidence. All lookup state is local to one run. */
public final class OsvHttpAdapter implements VulnerabilityProvider {

	private static final int MAX_COORDINATES = 500;
	private static final int MAX_PAGES_PER_QUERY = 8;
	private static final int MAX_IDS_PER_PAGE = 128;
	private static final int MAX_FINDINGS = 1_000;

	private final OsvHttpTransport transport;
	private final Duration scanTimeout;
	private final int batchSize;
	private final int maxRequests;
	private final int maxAdvisories;

	public OsvHttpAdapter() {
		this(OsvHttpTransport.PRODUCTION_ORIGIN, Duration.ofSeconds(5), Duration.ofSeconds(30), 40, 96, 64);
	}

	// Test construction accepts only an explicit loopback port or the production origin.
	OsvHttpAdapter(URI origin, Duration requestTimeout, Duration scanTimeout, int batchSize, int maxRequests,
			int maxAdvisories) {
		if (requestTimeout.isNegative() || requestTimeout.isZero() || scanTimeout.isNegative() || scanTimeout.isZero()
				|| batchSize < 1 || maxRequests < 1 || maxAdvisories < 1) {
			throw new IllegalArgumentException("OSV deadlines and limits must be positive.");
		}
		transport = new OsvHttpTransport(origin, requestTimeout);
		this.scanTimeout = scanTimeout;
		this.batchSize = batchSize;
		this.maxRequests = maxRequests;
		this.maxAdvisories = maxAdvisories;
	}

	@Override
	public Lookup lookup(Set<MavenCoordinate> coordinates) {
		Run run = new Run(new Budget(scanTimeout, maxRequests));
		List<Query> queries = coordinates.stream().limit(MAX_COORDINATES).map(Query::new).toList();
		if (queries.size() < coordinates.size()) {
			run.problems.add(Problem.OSV_LIMIT);
		}
		for (int start = 0; start < queries.size(); start += batchSize) {
			queryBatch(queries.subList(start, Math.min(start + batchSize, queries.size())), run);
		}
		return new Lookup(run.checked, run.findings, run.problems, run.withdrawn.size());
	}

	private void queryBatch(List<Query> queries, Run run) {
		List<Query> active = queries;
		for (int page = 1; !active.isEmpty(); page++) {
			JsonNode results;
			try {
				results = transport.exchange("/v1/querybatch", Map.of("queries", active.stream()
					.map(Query::wireQuery).toList()), run.budget).path("results");
				if (!results.isArray() || results.size() != active.size()) {
					throw new LookupException(Problem.OSV_INVALID_RESPONSE);
				}
			}
			catch (LookupException ex) {
				run.problems.add(ex.problem());
				return;
			}
			List<Query> next = new ArrayList<>();
			for (int index = 0; index < active.size(); index++) {
				Query query = active.get(index);
				try {
					processPage(results.path(index), query, run);
					if (query.pageToken == null) {
						if (query.complete) {
							run.checked.add(query.coordinate);
						}
					}
					else if (page < MAX_PAGES_PER_QUERY) {
						next.add(query);
					}
					else {
						run.problems.add(Problem.OSV_LIMIT);
					}
				}
				catch (LookupException ex) {
					run.problems.add(ex.problem());
				}
			}
			active = next;
		}
	}

	private void processPage(JsonNode result, Query query, Run run) throws LookupException {
		if (!result.isObject()) {
			throw new LookupException(Problem.OSV_INVALID_RESPONSE);
		}
		JsonNode advisories = result.path("vulns");
		JsonNode token = result.path("next_page_token");
		if (!result.isEmpty() && advisories.isMissingNode() && token.isMissingNode()) {
			throw new LookupException(Problem.OSV_INVALID_RESPONSE);
		}
		if (!advisories.isMissingNode()) {
			if (!advisories.isArray()) {
				throw new LookupException(Problem.OSV_INVALID_RESPONSE);
			}
			if (advisories.size() > MAX_IDS_PER_PAGE) {
				query.complete = false;
				run.problems.add(Problem.OSV_LIMIT);
			}
			advisories.valueStream().limit(MAX_IDS_PER_PAGE).forEach(hit -> collectFinding(hit, query, run));
		}
		if (token.isMissingNode()) {
			query.pageToken = null;
			return;
		}
		String value = OsvFindingMapper.text(result, "next_page_token", 2048);
		if (value == null || !value.chars().allMatch(c -> c > 32 && c < 127) || !query.seenTokens.add(value)) {
			throw new LookupException(Problem.OSV_INVALID_RESPONSE);
		}
		query.pageToken = value;
	}

	private void collectFinding(JsonNode hit, Query query, Run run) {
		try {
			String id = OsvFindingMapper.advisoryId(hit);
			Instant modified = OsvFindingMapper.modified(hit);
			if (!query.seenIds.add(id)) {
				Detail previous = run.details.get(id);
				if (previous != null && !previous.withdrawn() && previous.problem() == null) {
					checkRevision(previous, modified);
				}
				return;
			}
			Detail detail = detail(id, run);
			if (detail.problem() != null) {
				throw new LookupException(detail.problem());
			}
			if (detail.withdrawn()) {
				run.withdrawn.add(id);
				return;
			}
			checkRevision(detail, modified);
			if (run.findings.size() >= MAX_FINDINGS) {
				throw new LookupException(Problem.OSV_LIMIT);
			}
			run.findings.add(detail.finding(query.coordinate, id));
		}
		catch (LookupException ex) {
			query.complete = false;
			run.problems.add(ex.problem());
		}
	}

	private static void checkRevision(Detail detail, Instant batchModified) throws LookupException {
		if (batchModified == null) {
			return;
		}
		Instant detailModified = detail.modified();
		// OSV batch records can truncate revisions to microseconds while details retain nanoseconds.
		if (!batchModified.equals(detailModified)
				&& (detailModified == null || !batchModified.equals(detailModified.truncatedTo(ChronoUnit.MICROS)))) {
			throw new LookupException(Problem.OSV_INVALID_RESPONSE);
		}
	}

	private Detail detail(String id, Run run) {
		Detail existing = run.details.get(id);
		if (existing != null) {
			return existing;
		}
		if (run.details.size() >= maxAdvisories) {
			return new Detail(null, null, false, Problem.OSV_LIMIT, Map.of());
		}
		Detail detail;
		try {
			JsonNode advisory = transport.exchange("/v1/vulns/" + id, null, run.budget);
			boolean withdrawn = OsvFindingMapper.isWithdrawn(advisory, id);
			detail = new Detail(withdrawn ? null : advisory, withdrawn ? null : OsvFindingMapper.modified(advisory),
					withdrawn, null, new HashMap<>());
		}
		catch (LookupException ex) {
			detail = new Detail(null, null, false, ex.problem(), Map.of());
		}
		run.details.put(id, detail);
		return detail;
	}

	private record Detail(JsonNode advisory, Instant modified, boolean withdrawn, Problem problem,
			Map<String, VulnerabilityFinding> byPackage) {

		private VulnerabilityFinding finding(MavenCoordinate coordinate, String id) throws LookupException {
			String name = coordinate.packageName();
			VulnerabilityFinding packageFinding = byPackage.get(name);
			if (packageFinding == null) {
				packageFinding = OsvFindingMapper.finding(coordinate, id, advisory);
				byPackage.put(name, packageFinding);
				return packageFinding;
			}
			return new VulnerabilityFinding(coordinate, id, packageFinding.aliases(), packageFinding.summary(),
					packageFinding.severity(), packageFinding.affectedVersions(), packageFinding.affectedRanges(),
					packageFinding.fixedVersions(), packageFinding.references());
		}
	}

	private static final class Run {

		private final Budget budget;
		private final Map<String, Detail> details = new HashMap<>();
		private final Set<MavenCoordinate> checked = new LinkedHashSet<>();
		private final Set<String> withdrawn = new HashSet<>();
		private final List<VulnerabilityFinding> findings = new ArrayList<>();
		private final Set<Problem> problems = EnumSet.noneOf(Problem.class);

		private Run(Budget budget) {
			this.budget = budget;
		}
	}

	private static final class Query {

		private final MavenCoordinate coordinate;
		private final Set<String> seenTokens = new HashSet<>();
		private final Set<String> seenIds = new HashSet<>();
		private String pageToken;
		private boolean complete = true;

		private Query(MavenCoordinate coordinate) {
			this.coordinate = coordinate;
		}

		private Map<String, Object> wireQuery() {
			Map<String, Object> query = new LinkedHashMap<>();
			query.put("package", Map.of("name", coordinate.packageName(), "ecosystem", "Maven"));
			query.put("version", coordinate.version());
			if (pageToken != null) {
				query.put("page_token", pageToken);
			}
			return query;
		}
	}
}
