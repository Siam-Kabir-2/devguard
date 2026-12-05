package com.devguard.pipeline;

import com.devguard.pipeline.PipelineException.FailureCode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * Extracts a GitHub commit ZIP archive into a private workspace directory while enforcing path
 * containment, entry depth, file count, and decompressed byte caps to prevent zip-slip and zip
 * bomb attacks.
 */
final class BoundedZipExtractor {

	private static final Pattern WINDOWS_DRIVE = Pattern.compile("^[A-Za-z]:.*");
	private static final int BUFFER_SIZE = 8192;

	private final int maxFiles;
	private final long maxExtractedBytes;
	private final int maxDepth;

	BoundedZipExtractor(GitHubProperties properties) {
		this(properties.maxExtractedFiles(), properties.maxExtractedBytes(), properties.maxPathDepth());
	}

	BoundedZipExtractor(int maxFiles, long maxExtractedBytes, int maxDepth) {
		this.maxFiles = maxFiles;
		this.maxExtractedBytes = maxExtractedBytes;
		this.maxDepth = maxDepth;
	}

	ExtractionSummary extract(Path zipPath, Path destinationDir) {
		Path destinationReal;
		try {
			Files.createDirectories(destinationDir);
			destinationReal = destinationDir.toRealPath();
		}
		catch (IOException ex) {
			throw new PipelineException(FailureCode.UPSTREAM_UNAVAILABLE,
					"Could not prepare snapshot workspace directory.", ex);
		}

		try (ZipFile zipFile = new ZipFile(zipPath.toFile())) {
			String commonWrapper = detectSingleWrapperPrefix(zipFile);
			return extractEntries(zipFile, destinationReal, commonWrapper);
		}
		catch (ZipException ex) {
			throw new PipelineException(FailureCode.INVALID_RESPONSE, "GitHub returned a corrupt ZIP archive.", ex);
		}
		catch (IOException ex) {
			throw new PipelineException(FailureCode.UPSTREAM_UNAVAILABLE, "Failed to read repository archive.", ex);
		}
	}

	private String detectSingleWrapperPrefix(ZipFile zipFile) {
		Set<String> topSegments = new HashSet<>();
		boolean hasNestedFiles = false;
		Enumeration<? extends ZipEntry> entries = zipFile.entries();
		int inspected = 0;
		while (entries.hasMoreElements()) {
			inspected++;
			if (inspected > maxFiles * 4L) {
				throw new PipelineException(FailureCode.ARCHIVE_LIMIT_EXCEEDED,
						"Repository archive contains too many entries.");
			}
			ZipEntry entry = entries.nextElement();
			String rawName = validateRawEntryName(entry.getName());
			String trimmed = stripTrailingSlash(rawName);
			if (trimmed.isEmpty()) {
				continue;
			}
			int slash = trimmed.indexOf('/');
			if (slash == -1) {
				if (!entry.isDirectory()) {
					return null;
				}
				topSegments.add(trimmed);
			}
			else {
				hasNestedFiles = true;
				topSegments.add(trimmed.substring(0, slash));
			}
			if (topSegments.size() > 1) {
				return null;
			}
		}
		if (hasNestedFiles && topSegments.size() == 1) {
			return topSegments.iterator().next() + "/";
		}
		return null;
	}

	private ExtractionSummary extractEntries(ZipFile zipFile, Path destinationReal, String commonWrapper)
			throws IOException {
		int filesExtracted = 0;
		long bytesExtracted = 0;
		byte[] buffer = new byte[BUFFER_SIZE];
		Enumeration<? extends ZipEntry> entries = zipFile.entries();
		while (entries.hasMoreElements()) {
			ZipEntry entry = entries.nextElement();
			String rawName = validateRawEntryName(entry.getName());
			if (commonWrapper != null) {
				if (!rawName.startsWith(commonWrapper)) {
					continue;
				}
				rawName = rawName.substring(commonWrapper.length());
			}
			String relative = stripTrailingSlash(rawName);
			if (relative.isEmpty()) {
				continue;
			}
			Path target = resolveSafeTarget(destinationReal, relative);
			if (entry.isDirectory()) {
				createDirectoriesSafely(destinationReal, target);
				continue;
			}
			filesExtracted++;
			if (filesExtracted > maxFiles) {
				throw new PipelineException(FailureCode.ARCHIVE_LIMIT_EXCEEDED,
						"Repository archive exceeds maximum file count.");
			}
			createDirectoriesSafely(destinationReal, target.getParent());
			try (InputStream in = zipFile.getInputStream(entry); var out = Files.newOutputStream(target)) {
				int read;
				while ((read = in.read(buffer)) != -1) {
					bytesExtracted += read;
					if (bytesExtracted > maxExtractedBytes) {
						throw new PipelineException(FailureCode.ARCHIVE_LIMIT_EXCEEDED,
								"Repository archive exceeds maximum extracted size.");
					}
					out.write(buffer, 0, read);
				}
			}
		}
		return new ExtractionSummary(filesExtracted, bytesExtracted);
	}

	private String validateRawEntryName(String name) {
		if (name == null || name.isEmpty() || name.indexOf('\0') >= 0 || name.contains("\\")
				|| name.startsWith("/") || WINDOWS_DRIVE.matcher(name).matches()) {
			throw new PipelineException(FailureCode.ARCHIVE_UNSAFE, "Archive contains an unsafe entry path.");
		}
		String[] segments = name.split("/");
		for (String segment : segments) {
			if ("..".equals(segment) || ".".equals(segment)) {
				throw new PipelineException(FailureCode.ARCHIVE_UNSAFE, "Archive contains a path traversal entry.");
			}
		}
		return name;
	}

	private Path resolveSafeTarget(Path destinationReal, String relative) {
		Path relPath = Path.of(relative);
		if (relPath.isAbsolute() || relPath.getNameCount() > maxDepth) {
			throw new PipelineException(FailureCode.ARCHIVE_LIMIT_EXCEEDED,
					"Archive path exceeds maximum allowed directory depth.");
		}
		Path target = destinationReal.resolve(relPath).normalize();
		if (!target.startsWith(destinationReal) || target.equals(destinationReal)) {
			throw new PipelineException(FailureCode.ARCHIVE_UNSAFE, "Archive entry escapes workspace root.");
		}
		return target;
	}

	private static void createDirectoriesSafely(Path root, Path dir) throws IOException {
		if (dir == null || dir.equals(root)) {
			return;
		}
		Path current = root;
		for (Path part : root.relativize(dir)) {
			current = current.resolve(part);
			if (Files.exists(current)) {
				if (Files.isSymbolicLink(current) || !Files.isDirectory(current)) {
					throw new PipelineException(FailureCode.ARCHIVE_UNSAFE, "Workspace encountered unsafe directory.");
				}
			}
			else {
				Files.createDirectory(current);
			}
		}
	}

	private static String stripTrailingSlash(String name) {
		int end = name.length();
		while (end > 0 && name.charAt(end - 1) == '/') {
			end--;
		}
		return name.substring(0, end);
	}

	record ExtractionSummary(int filesExtracted, long bytesExtracted) {
	}
}
