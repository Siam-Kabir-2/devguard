package com.devguard.pipeline;

import com.devguard.pipeline.BoundedZipExtractor.ExtractionSummary;
import com.devguard.pipeline.PipelineException.FailureCode;
import com.devguard.project.GitHubRepository;
import com.devguard.qualityscan.QualityProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Resolves a public GitHub repository to an immutable commit SHA and materializes a bounded,
 * read-only snapshot inside the configured allowed scan root for OSV and PMD analysis.
 */
public class GitHubSnapshotProvider implements RepositorySnapshotProvider {

	private final GitHubMetadataResolver metadataResolver;
	private final GitHubHttpTransport transport;
	private final BoundedZipExtractor extractor;
	private final Path allowedRoot;

	public GitHubSnapshotProvider(GitHubProperties properties, QualityProperties qualityProperties) {
		this(new GitHubHttpTransport(properties), new BoundedZipExtractor(properties),
				qualityProperties.effectiveAllowedRoot());
	}

	GitHubSnapshotProvider(GitHubHttpTransport transport, BoundedZipExtractor extractor, Path allowedRoot) {
		this.transport = transport;
		this.metadataResolver = new GitHubMetadataResolver(transport);
		this.extractor = extractor;
		this.allowedRoot = allowedRoot;
	}

	@Override
	public RepositoryMetadata fetchMetadata(GitHubRepository repository) {
		return metadataResolver.fetchMetadata(repository);
	}

	@Override
	public RepositorySnapshot fetchSnapshot(GitHubRepository repository, String requestedBranch) {
		RepositoryMetadata metadata = metadataResolver.fetchMetadata(repository);
		String branch = (requestedBranch != null && !requestedBranch.isBlank())
				? requestedBranch.trim()
				: metadata.defaultBranch();
		String commitSha = metadataResolver.resolveCommitSha(repository, branch);

		Path zipFile = null;
		Path workspaceRoot = null;
		try {
			Files.createDirectories(allowedRoot);
			zipFile = Files.createTempFile(allowedRoot, "devguard-archive-", ".zip");
			String owner = GitHubHttpTransport.encodePathSegment(metadata.owner());
			String name = GitHubHttpTransport.encodePathSegment(metadata.repository());
			transport.downloadArchive("/repos/" + owner + "/" + name + "/zipball/" + commitSha, zipFile);

			workspaceRoot = Files.createTempDirectory(allowedRoot, "devguard-scan-");
			ExtractionSummary summary = extractor.extract(zipFile, workspaceRoot);
			return new RepositorySnapshot(metadata.owner(), metadata.repository(), branch, commitSha,
					workspaceRoot, summary.filesExtracted(), summary.bytesExtracted());
		}
		catch (RuntimeException ex) {
			cleanupDirectory(workspaceRoot);
			throw ex;
		}
		catch (IOException ex) {
			cleanupDirectory(workspaceRoot);
			throw new PipelineException(FailureCode.UPSTREAM_UNAVAILABLE,
					"Failed to create temporary snapshot workspace.", ex);
		}
		finally {
			if (zipFile != null) {
				try {
					Files.deleteIfExists(zipFile);
				}
				catch (IOException ignored) {
				}
			}
		}
	}

	private static void cleanupDirectory(Path workspaceRoot) {
		if (workspaceRoot == null) {
			return;
		}
		new RepositorySnapshot("cleanup", "cleanup", "cleanup", "0".repeat(40), workspaceRoot, 0, 0).close();
	}
}
