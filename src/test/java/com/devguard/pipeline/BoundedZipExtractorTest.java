package com.devguard.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devguard.pipeline.PipelineException.FailureCode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BoundedZipExtractorTest {

	@TempDir
	Path tempDir;

	@Test
	void extractsGitHubWrappedArchiveAndStripsSingleRootPrefix() throws IOException {
		Path zip = tempDir.resolve("repo.zip");
		writeZip(zip,
				entry("octo-demo-abc1234/", null),
				entry("octo-demo-abc1234/pom.xml", "<project/>"),
				entry("octo-demo-abc1234/src/main/java/App.java", "class App {}"));

		Path dest = tempDir.resolve("out");
		BoundedZipExtractor extractor = new BoundedZipExtractor(50, 1024 * 1024, 10);
		BoundedZipExtractor.ExtractionSummary summary = extractor.extract(zip, dest);

		assertThat(summary.filesExtracted()).isEqualTo(2);
		assertThat(dest.resolve("pom.xml")).exists();
		assertThat(dest.resolve("src/main/java/App.java")).exists();
	}

	@Test
	void rejectsZipSlipTraversalAndAbsolutePaths() throws IOException {
		Path traversalZip = tempDir.resolve("traversal.zip");
		writeZip(traversalZip, entry("repo/../../outside.txt", "pwned"));

		BoundedZipExtractor extractor = new BoundedZipExtractor(50, 1024 * 1024, 10);
		assertThatThrownBy(() -> extractor.extract(traversalZip, tempDir.resolve("out1")))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.ARCHIVE_UNSAFE);

		Path absoluteZip = tempDir.resolve("absolute.zip");
		writeZip(absoluteZip, entry("/etc/passwd", "root"));
		assertThatThrownBy(() -> extractor.extract(absoluteZip, tempDir.resolve("out2")))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.ARCHIVE_UNSAFE);
	}

	@Test
	void rejectsExtractedSizeFileCountAndDepthLimits() throws IOException {
		Path oversizedZip = tempDir.resolve("oversized.zip");
		writeZip(oversizedZip, entry("repo/big.txt", "a".repeat(200)));

		BoundedZipExtractor smallByteLimit = new BoundedZipExtractor(50, 100, 10);
		assertThatThrownBy(() -> smallByteLimit.extract(oversizedZip, tempDir.resolve("out-bytes")))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.ARCHIVE_LIMIT_EXCEEDED);

		Path manyFilesZip = tempDir.resolve("many.zip");
		writeZip(manyFilesZip, entry("repo/a.txt", "1"), entry("repo/b.txt", "2"));
		BoundedZipExtractor oneFileLimit = new BoundedZipExtractor(1, 1024, 10);
		assertThatThrownBy(() -> oneFileLimit.extract(manyFilesZip, tempDir.resolve("out-files")))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.ARCHIVE_LIMIT_EXCEEDED);

		Path deepZip = tempDir.resolve("deep.zip");
		writeZip(deepZip, entry("repo/a/b/c/d.txt", "deep"));
		BoundedZipExtractor shallowLimit = new BoundedZipExtractor(50, 1024, 2);
		assertThatThrownBy(() -> shallowLimit.extract(deepZip, tempDir.resolve("out-depth")))
				.isInstanceOf(PipelineException.class)
				.extracting("failureCode")
				.isEqualTo(FailureCode.ARCHIVE_LIMIT_EXCEEDED);
	}

	private record EntrySpec(String name, String content) {
	}

	private static EntrySpec entry(String name, String content) {
		return new EntrySpec(name, content);
	}

	private static void writeZip(Path path, EntrySpec... entries) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(out)) {
			for (EntrySpec spec : entries) {
				zip.putNextEntry(new ZipEntry(spec.name()));
				if (spec.content() != null) {
					zip.write(spec.content().getBytes(StandardCharsets.UTF_8));
				}
				zip.closeEntry();
			}
		}
		Files.write(path, out.toByteArray());
	}
}
