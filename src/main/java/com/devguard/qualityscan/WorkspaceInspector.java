package com.devguard.qualityscan;

import java.io.IOException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Decides which files PMD may read. Only regular {@code .java} files below the workspace are
 * accepted. Symbolic links are never followed, and file size, count, depth and visited entries are
 * capped. Nothing in the workspace is executed or modified.
 */
@Component
public class WorkspaceInspector {

	static final int MAX_ENTRIES = 50_000;

	private final QualityProperties properties;

	public WorkspaceInspector(QualityProperties properties) {
		this.properties = properties;
	}

	public WorkspaceInspection inspect(Path workspace) {
		Path root = resolveWorkspace(workspace);
		Collector collector = new Collector(properties);
		try {
			Files.walkFileTree(root, EnumSet.noneOf(FileVisitOption.class), properties.maxDepth(), collector);
		}
		catch (IOException ex) {
			throw new WorkspaceRejectedException("The workspace could not be read.");
		}
		return new WorkspaceInspection(root, collector.files, collector.found, collector.skipped,
				collector.truncated);
	}

	private Path resolveWorkspace(Path workspace) {
		if (workspace == null) {
			throw new WorkspaceRejectedException("No workspace was supplied.");
		}
		try {
			Path real = workspace.toRealPath();
			Path allowed = properties.effectiveAllowedRoot().toRealPath();
			if (!Files.isDirectory(real) || real.equals(allowed) || !real.startsWith(allowed)) {
				throw new WorkspaceRejectedException("The workspace is not an allowed directory.");
			}
			return real;
		}
		catch (IOException | RuntimeException ex) {
			if (ex instanceof WorkspaceRejectedException rejected) {
				throw rejected;
			}
			throw new WorkspaceRejectedException("The workspace could not be resolved.");
		}
	}

	private static final class Collector extends SimpleFileVisitor<Path> {

		private final QualityProperties limits;

		private final List<Path> files = new ArrayList<>();

		private int entries;

		private int found;

		private int skipped;

		private long totalBytes;

		private boolean truncated;

		Collector(QualityProperties limits) {
			this.limits = limits;
		}

		@Override
		public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
			return countEntry() ? FileVisitResult.CONTINUE : FileVisitResult.TERMINATE;
		}

		@Override
		public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
			if (!countEntry()) {
				return FileVisitResult.TERMINATE;
			}
			if (attrs.isDirectory()) {
				// Directory at the depth limit: its contents were not visited.
				truncated = true;
				return FileVisitResult.CONTINUE;
			}
			if (!attrs.isRegularFile() || attrs.isSymbolicLink()
					|| !file.getFileName().toString().endsWith(".java")) {
				return FileVisitResult.CONTINUE;
			}
			found++;
			if (attrs.size() > limits.maxFileBytes() || files.size() >= limits.maxFiles()
					|| totalBytes + attrs.size() > limits.maxTotalBytes()) {
				skipped++;
				return FileVisitResult.CONTINUE;
			}
			totalBytes += attrs.size();
			files.add(file);
			return FileVisitResult.CONTINUE;
		}

		@Override
		public FileVisitResult visitFileFailed(Path file, IOException exc) {
			skipped++;
			return FileVisitResult.CONTINUE;
		}

		private boolean countEntry() {
			entries++;
			if (entries > MAX_ENTRIES) {
				truncated = true;
				return false;
			}
			return true;
		}
	}
}
