package com.devguard.qualityscan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorkspaceInspectorTest {

	@TempDir
	Path sandbox;

	Path workspace;

	@BeforeEach
	void setUp() throws IOException {
		workspace = Files.createDirectories(sandbox.resolve("ws"));
	}

	private WorkspaceInspector inspector(int maxFiles, long maxFileBytes, int maxDepth) {
		return new WorkspaceInspector(new QualityProperties(sandbox, maxFiles, maxFileBytes, 1_000_000, maxDepth,
				Duration.ofSeconds(5), 100));
	}

	private Path write(String relative, String content) throws IOException {
		Path file = workspace.resolve(relative);
		Files.createDirectories(file.getParent());
		return Files.writeString(file, content);
	}

	@Test
	void acceptsOnlyRegularJavaFilesBelowTheWorkspace() throws IOException {
		write("src/A.java", "class A {}");
		write("src/deep/B.java", "class B {}");
		write("README.md", "# readme");
		write("src/notes.txt", "text");

		WorkspaceInspection result = inspector(10, 1000, 10).inspect(workspace);

		assertThat(result.javaFilesFound()).isEqualTo(2);
		assertThat(result.files()).hasSize(2).allSatisfy(file -> assertThat(file).startsWith(result.root()));
		assertThat(result.skipped()).isZero();
		assertThat(result.walkTruncated()).isFalse();
	}

	@Test
	void reportsNoFilesForAWorkspaceWithoutJava() throws IOException {
		write("pom.xml", "<project/>");

		WorkspaceInspection result = inspector(10, 1000, 10).inspect(workspace);

		assertThat(result.javaFilesFound()).isZero();
		assertThat(result.files()).isEmpty();
	}

	@Test
	void skipsFilesOverTheSizeLimit() throws IOException {
		write("Small.java", "class Small {}");
		write("Big.java", "class Big {" + " ".repeat(500) + "}");

		WorkspaceInspection result = inspector(10, 100, 10).inspect(workspace);

		assertThat(result.javaFilesFound()).isEqualTo(2);
		assertThat(result.files()).hasSize(1);
		assertThat(result.skipped()).isEqualTo(1);
	}

	@Test
	void stopsAtTheFileCountLimitAndCountsTheRestAsSkipped() throws IOException {
		for (int i = 0; i < 5; i++) {
			write("F" + i + ".java", "class F" + i + " {}");
		}

		WorkspaceInspection result = inspector(3, 1000, 10).inspect(workspace);

		assertThat(result.files()).hasSize(3);
		assertThat(result.javaFilesFound()).isEqualTo(5);
		assertThat(result.skipped()).isEqualTo(2);
	}

	@Test
	void marksTheWalkTruncatedWhenDirectoriesAreTooDeep() throws IOException {
		write("a/b/c/d/Deep.java", "class Deep {}");

		WorkspaceInspection result = inspector(10, 1000, 2).inspect(workspace);

		assertThat(result.walkTruncated()).isTrue();
		assertThat(result.files()).isEmpty();
	}

	@Test
	void neverFollowsSymbolicLinks() throws IOException {
		Path outside = Files.createDirectories(sandbox.resolve("outside"));
		Path secret = Files.writeString(outside.resolve("Secret.java"), "class Secret {}");
		try {
			Files.createSymbolicLink(workspace.resolve("Link.java"), secret);
			Files.createSymbolicLink(workspace.resolve("linked-dir"), outside);
		}
		catch (UnsupportedOperationException | IOException | SecurityException ex) {
			Assumptions.abort("Symbolic links are not available on this system");
		}
		write("Real.java", "class Real {}");

		WorkspaceInspection result = inspector(10, 1000, 10).inspect(workspace);

		assertThat(result.files()).hasSize(1);
		assertThat(result.files().get(0).getFileName().toString()).isEqualTo("Real.java");
	}

	@Test
	void rejectsAWorkspaceOutsideTheAllowedRoot() throws IOException {
		Path elsewhere = Files.createTempDirectory("devguard-elsewhere");
		try {
			assertThatThrownBy(() -> inspector(10, 1000, 10).inspect(elsewhere))
				.isInstanceOf(WorkspaceRejectedException.class);
		}
		finally {
			Files.deleteIfExists(elsewhere);
		}
	}

	@Test
	void rejectsTheAllowedRootItselfMissingPathsFilesAndNull() throws IOException {
		Path file = Files.writeString(sandbox.resolve("not-a-dir.java"), "class X {}");
		WorkspaceInspector inspector = inspector(10, 1000, 10);

		assertThatThrownBy(() -> inspector.inspect(sandbox)).isInstanceOf(WorkspaceRejectedException.class);
		assertThatThrownBy(() -> inspector.inspect(sandbox.resolve("missing")))
			.isInstanceOf(WorkspaceRejectedException.class);
		assertThatThrownBy(() -> inspector.inspect(file)).isInstanceOf(WorkspaceRejectedException.class);
		assertThatThrownBy(() -> inspector.inspect(null)).isInstanceOf(WorkspaceRejectedException.class);
	}

	@Test
	void rejectsNonPositiveLimits() {
		assertThatThrownBy(() -> new QualityProperties(null, 0, 1, 1, 1, Duration.ofSeconds(1), 1))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new QualityProperties(null, 1, 1, 1, 1, Duration.ZERO, 1))
			.isInstanceOf(IllegalArgumentException.class);
	}
}
