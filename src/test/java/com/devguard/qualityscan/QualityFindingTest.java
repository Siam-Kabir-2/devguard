package com.devguard.qualityscan;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class QualityFindingTest {

	@Test
	void collapsesControlCharactersAndWhitespaceInMessages() {
		QualityFinding finding = new QualityFinding("a/B.java", "UnusedLocalVariable", 4, 3,
				"  Avoid\n\tunused \u0000 variables  ");

		assertThat(finding.message()).isEqualTo("Avoid unused variables");
	}

	@Test
	void truncatesVeryLongMessages() {
		QualityFinding finding = new QualityFinding("A.java", "Rule", 1, 3, "x".repeat(1000));

		assertThat(finding.message()).hasSize(QualityFinding.MAX_MESSAGE_LENGTH).endsWith("\u2026");
	}

	@Test
	void keepsMarkupAsPlainTextForTheTemplateToEscape() {
		QualityFinding finding = new QualityFinding("A.java", "Rule", 1, 3, "<script>alert(1)</script>");

		assertThat(finding.message()).isEqualTo("<script>alert(1)</script>");
	}

	@Test
	void normalizesPathSeparatorsAndClampsNumbers() {
		QualityFinding finding = new QualityFinding("src\\main\\A.java", "Rule", -5, 99, null);

		assertThat(finding.path()).isEqualTo("src/main/A.java");
		assertThat(finding.line()).isZero();
		assertThat(finding.priority()).isEqualTo(5);
		assertThat(finding.message()).isEmpty();
	}
}
