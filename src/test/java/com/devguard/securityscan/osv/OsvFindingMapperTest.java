package com.devguard.securityscan.osv;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devguard.securityscan.MavenCoordinate;
import com.devguard.securityscan.VulnerabilityFinding;
import com.devguard.securityscan.VulnerabilityFinding.Level;
import com.devguard.securityscan.VulnerabilityFinding.Severity;
import com.devguard.securityscan.osv.OsvHttpTransport.LookupException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

class OsvFindingMapperTest {

	private static final String ID = "GHSA-test-test-test";
	private static final MavenCoordinate COORDINATE = new MavenCoordinate("org.example", "core", "1.0");
	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Test
	void normalizesMatchingPackageDetailsAndPublishedFixesOnly() throws Exception {
		var advisory = JSON.readTree("""
				{
				  "id":"GHSA-test-test-test", "summary":"Example advisory",
				  "aliases":["CVE-2099-0101","CVE-2099-0101","https://invalid", "GHSA-test-test-test"],
				  "severity":[{"type":"CVSS_V3","score":"CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H"}],
				  "affected":[
				    {"package":{"ecosystem":"Maven","name":"org.example:other"},
				     "ranges":[{"type":"ECOSYSTEM","events":[{"fixed":"9.9"}]}]},
				    {"package":{"ecosystem":"Maven","name":"org.example:core"},
				     "severity":[{"type":"CVSS_V3","score":"CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:L/I:N/A:N","source":"vendor"}],
				     "versions":["1.0","1.0","1.1"],
				     "ranges":[
				       {"type":"ECOSYSTEM","events":[{"introduced":"0"},{"fixed":"1.2"}]},
				       {"type":"ECOSYSTEM","events":[{"introduced":"2.0"},{"last_affected":"2.1"},{"limit":"2.2"}]},
				       {"type":"GIT","events":[{"fixed":"abcdeadbeef"}]}
				     ]}
				  ],
				  "references":[
				    {"type":"ADVISORY","url":"https://example.org/advisory"},
				    {"type":"ADVISORY","url":"https://example.org/advisory"},
				    {"type":"WEB","url":"javascript:alert(1)"},
				    {"type":"WEB","url":"https://name@example.org/"},
				    {"type":"WEB","url":"//example.org/"},
				    {"type":"WEB","url":"file:///password.txt"}
				  ]
				}
				""");
		VulnerabilityFinding result = OsvFindingMapper.finding(COORDINATE, ID, advisory);
		assertThat(result.advisoryId()).isEqualTo(ID);
		assertThat(result.coordinate()).isEqualTo(COORDINATE);
		assertThat(result.summary()).isEqualTo("Example advisory");
		assertThat(result.aliases()).containsExactly("CVE-2099-0101");
		assertThat(result.affectedVersions()).containsExactly("1.0", "1.1");
		assertThat(result.affectedRanges()).hasSize(3);
		assertThat(result.fixedVersions()).containsExactly("1.2");
		assertThat(result.references()).singleElement().satisfies(reference ->
				assertThat(reference.url()).hasToString("https://example.org/advisory"));
		assertThat(result.severity()).isEqualTo(new Severity(Level.MEDIUM, 5.3, "3.1",
				"CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:L/I:N/A:N", "vendor"));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			CVSS_V3 | CVSS:3.0/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H | 3.0 | 9.8 | CRITICAL
			CVSS_V3 | CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H | 3.1 | 9.8 | CRITICAL
			CVSS_V3 | CVSS:3.1/A:N/I:N/C:N/S:U/UI:N/PR:N/AC:L/AV:N | 3.1 | 0.0 | NONE
			CVSS_V4 | CVSS:4.0/AV:N/AC:L/AT:N/PR:N/UI:N/VC:H/VI:H/VA:H/SC:H/SI:H/SA:H | 4.0 | 10.0 | CRITICAL
			""")
	void scoresSupportedBaseVectorsUsingTheCalculator(String type, String vector, String version, double score, Level level)
			throws Exception {
		assertThat(severity(type, vector)).isEqualTo(new Severity(level, score, version, vector, "OSV advisory"));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			CVSS_V3 | CVSS:3.1/AV:N
			CVSS_V3 | CVSS:3.1/AV:N/AV:P/PR:N/UI:N/S:U/C:H/I:H/A:H
			CVSS_V3 | CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:X
			CVSS_V3 | CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:H/I:H/A:H/E:P
			CVSS_V4 | CVSS:4.0/AC:L/AV:N/AT:N/PR:N/UI:N/VC:H/VI:H/VA:H/SC:H/SI:H/SA:H
			CVSS_V3 | 9.2
			CVSS_V2 | AV:N/AC:L/Au:N/C:P/I:P/A:P
			SOME_TYPE | 10
			""")
	void unsupportedOrInvalidVectorsRetainProvenanceWithoutAScore(String type, String vector) throws Exception {
		Severity severity = severity(type, vector);
		assertThat(severity.level()).isEqualTo(Level.UNKNOWN);
		assertThat(severity.score()).isNull();
		assertThat(severity.vector()).isEqualTo(vector);
	}

	@Test
	void mapsPublishedGhsaLabelWithoutInventingScoreAndLeavesMissingSeverityUnknown() throws Exception {
		var advisory = JSON.readTree("""
				{"database_specific":{"severity":"MODERATE"},
				 "affected":[{"package":{"ecosystem":"Maven","name":"org.example:core"}}]}
				""");
		assertThat(OsvFindingMapper.finding(COORDINATE, ID, advisory).severity())
			.isEqualTo(new Severity(Level.MEDIUM, null, null, null, "GitHub Advisory Database"));
		assertThat(OsvFindingMapper.finding(COORDINATE, "OSV-TEST-1", advisory).severity())
			.isEqualTo(new Severity(Level.UNKNOWN, null, null, null, null));
	}

	@Test
	void rejectsAnAdvisoryForTheWrongPackage() {
		var advisory = JSON.readTree("""
				{"affected":[{"package":{"ecosystem":"Maven","name":"org.example:other"}}]}
				""");
		assertThatThrownBy(() -> OsvFindingMapper.finding(COORDINATE, ID, advisory)).isInstanceOf(LookupException.class);
	}

	private static Severity severity(String type, String vector) throws LookupException {
		var advisory = JSON.readTree("""
				{"severity":[{"type":"%s","score":"%s"}],
				 "affected":[{"package":{"ecosystem":"Maven","name":"org.example:core"}}]}
				""".formatted(type, vector));
		return OsvFindingMapper.finding(COORDINATE, ID, advisory).severity();
	}
}
