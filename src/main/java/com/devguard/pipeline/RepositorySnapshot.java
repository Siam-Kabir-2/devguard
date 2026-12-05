package com.devguard.pipeline;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Immutable commit-pinned local workspace created inside the configured allowed scan root.
 * Closing the snapshot deletes the temporary directory tree without following symbolic links.
 */
public final class RepositorySnapshot implements AutoCloseable {

	private static final Logger log = LoggerFactory.getLogger(RepositorySnapshot.class);

	private final String owner;
	private final String repository;
	private final String branch;
	private final String commitSha;
	private final Path workspaceRoot;
	private final int filesExtracted;
	private final long bytesExtracted;

	public RepositorySnapshot(String owner, String repository, String branch, String commitSha,
			Path workspaceRoot, int filesExtracted, long bytesExtracted) {
		this.owner = Objects.requireNonNull(owner, "owner");
		this.repository = Objects.requireNonNull(repository, "repository");
		this.branch = Objects.requireNonNull(branch, "branch");
		this.commitSha = Objects.requireNonNull(commitSha, "commitSha");
		this.workspaceRoot = Objects.requireNonNull(workspaceRoot, "workspaceRoot");
		this.filesExtracted = filesExtracted;
		this.bytesExtracted = bytesExtracted;
	}

	public String owner() {
		return owner;
	}

	public String repository() {
		return repository;
	}

	public String branch() {
		return branch;
	}

	public String commitSha() {
		return commitSha;
	}

	public Path workspaceRoot() {
		return workspaceRoot;
	}

	public int filesExtracted() {
		return filesExtracted;
	}

	public long bytesExtracted() {
		return bytesExtracted;
	}

	@Override
	public void close() {
		if (!Files.exists(workspaceRoot)) {
			return;
		}
		try {
			Files.walkFileTree(workspaceRoot, new SimpleFileVisitor<>() {
				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
					Files.deleteIfExists(file);
					return FileVisitResult.CONTINUE;
				}

				@Override
				public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
					Files.deleteIfExists(dir);
					return FileVisitResult.CONTINUE;
				}
			});
		}
		catch (IOException ex) {
			log.warn("Failed to clean up temporary snapshot workspace {}", workspaceRoot, ex);
		}
	}
}
