package com.devguard.qualityscan;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.sourceforge.pmd.PMDConfiguration;
import net.sourceforge.pmd.PMDVersion;
import net.sourceforge.pmd.PmdAnalysis;
import net.sourceforge.pmd.reporting.Report;
import net.sourceforge.pmd.reporting.RuleViolation;
import org.springframework.stereotype.Component;

/**
 * Embedded PMD (no CLI, no process, no shell). Only the DevGuard rule set from the classpath is
 * loaded, and only the files passed in are analysed. This is the only class that uses PMD types, so
 * a PMD upgrade that renames something is fixed here.
 */
@Component
public class EmbeddedPmdRunner implements PmdRunner {

	static final String RULESET_RESOURCE = "rulesets/devguard/java.xml";

	@Override
	public RawPmdReport run(List<Path> files) throws Exception {
		PMDConfiguration configuration = new PMDConfiguration();
		configuration.setThreads(1);
		try (PmdAnalysis analysis = PmdAnalysis.create(configuration)) {
			analysis.addRuleSet(analysis.newRuleSetLoader().loadFromResource(RULESET_RESOURCE));
			for (Path file : files) {
				analysis.files().addFile(file);
			}
			Report report = analysis.performAnalysisAndCollectReport();

			List<RawViolation> violations = new ArrayList<>();
			for (RuleViolation violation : report.getViolations()) {
				violations.add(new RawViolation(violation.getFileId().getAbsolutePath(),
						violation.getRule().getName(), violation.getRule().getPriority().getPriority(),
						violation.getBeginLine(), violation.getDescription()));
			}
			List<RawProcessingError> errors = new ArrayList<>();
			for (Report.ProcessingError error : report.getProcessingErrors()) {
				errors.add(new RawProcessingError(error.getFileId().getAbsolutePath()));
			}
			return new RawPmdReport(violations, errors);
		}
	}

	@Override
	public String version() {
		return PMDVersion.VERSION;
	}
}
