package com.devguard.qualityscan;

import java.nio.file.Path;
import java.util.List;

/**
 * Java files that may be analysed plus what was left out and why.
 *
 * @param root real path of the workspace; every file is below it
 * @param files absolute paths of files accepted for analysis
 * @param javaFilesFound regular {@code .java} files seen, including skipped ones
 * @param skipped files not analysed (too large, over a limit or unreadable)
 * @param walkTruncated the tree was not fully visited (too deep or too many entries)
 */
public record WorkspaceInspection(Path root, List<Path> files, int javaFilesFound, int skipped,
		boolean walkTruncated) {

	public WorkspaceInspection {
		files = List.copyOf(files);
	}
}
