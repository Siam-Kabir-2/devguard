-- Analysis runs, normalized scan evidence, release reports, and audit events (issue #9).
CREATE TABLE analysis_runs (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    project_id BIGINT NOT NULL REFERENCES projects (id),
    requested_by BIGINT NOT NULL REFERENCES users (id),
    policy_id BIGINT NOT NULL REFERENCES release_policies (id),
    policy_label VARCHAR(160) NOT NULL,
    max_critical_vulnerabilities INTEGER NOT NULL CHECK (max_critical_vulnerabilities >= 0),
    max_high_vulnerabilities INTEGER NOT NULL CHECK (max_high_vulnerabilities >= 0),
    max_major_quality_issues INTEGER NOT NULL CHECK (max_major_quality_issues >= 0),
    max_total_quality_issues INTEGER NOT NULL CHECK (max_total_quality_issues >= 0),
    require_successful_ci BOOLEAN NOT NULL,
    commit_sha VARCHAR(40),
    status VARCHAR(16) NOT NULL,
    failure_code VARCHAR(64),
    failure_message VARCHAR(300),
    requested_at TIMESTAMP WITH TIME ZONE NOT NULL,
    started_at TIMESTAMP WITH TIME ZONE,
    finished_at TIMESTAMP WITH TIME ZONE
);

CREATE UNIQUE INDEX uq_analysis_runs_active_project
    ON analysis_runs (project_id)
    WHERE status IN ('QUEUED', 'RUNNING');
CREATE INDEX ix_analysis_runs_project_requested
    ON analysis_runs (project_id, requested_at DESC, id DESC);

CREATE TABLE scan_results (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    analysis_run_id BIGINT NOT NULL REFERENCES analysis_runs (id),
    scan_type VARCHAR(16) NOT NULL,
    outcome VARCHAR(16) NOT NULL,
    tool_name VARCHAR(64),
    tool_version VARCHAR(64),
    total_count INTEGER NOT NULL DEFAULT 0,
    note VARCHAR(300),
    coverage_summary VARCHAR(400),
    failure_code VARCHAR(64),
    started_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_scan_results_run_type UNIQUE (analysis_run_id, scan_type)
);

CREATE TABLE vulnerability_findings (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    scan_result_id BIGINT NOT NULL REFERENCES scan_results (id),
    package_name VARCHAR(255) NOT NULL,
    package_version VARCHAR(120) NOT NULL,
    advisory_id VARCHAR(80) NOT NULL,
    severity VARCHAR(16) NOT NULL,
    cvss_score DOUBLE PRECISION,
    summary VARCHAR(500),
    fixed_versions VARCHAR(300),
    reference_url VARCHAR(500),
    CONSTRAINT uq_vulnerability_findings_run UNIQUE (scan_result_id, package_name, package_version, advisory_id)
);

CREATE INDEX ix_vulnerability_findings_scan ON vulnerability_findings (scan_result_id, id);

CREATE TABLE quality_findings (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    scan_result_id BIGINT NOT NULL REFERENCES scan_results (id),
    file_path VARCHAR(500) NOT NULL,
    rule_id VARCHAR(120) NOT NULL,
    line_number INTEGER NOT NULL,
    priority INTEGER NOT NULL,
    message VARCHAR(300) NOT NULL
);

CREATE INDEX ix_quality_findings_scan ON quality_findings (scan_result_id, priority, id);

CREATE TABLE pipeline_runs (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    scan_result_id BIGINT NOT NULL REFERENCES scan_results (id),
    provider_run_id BIGINT NOT NULL,
    workflow_name VARCHAR(160) NOT NULL,
    head_sha VARCHAR(40) NOT NULL,
    status VARCHAR(32) NOT NULL,
    conclusion VARCHAR(32),
    run_url VARCHAR(500),
    started_at TIMESTAMP WITH TIME ZONE,
    completed_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX ix_pipeline_runs_scan ON pipeline_runs (scan_result_id, id);

CREATE TABLE release_reports (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    analysis_run_id BIGINT NOT NULL UNIQUE REFERENCES analysis_runs (id),
    decision VARCHAR(16) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE release_gate_results (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    release_report_id BIGINT NOT NULL REFERENCES release_reports (id),
    gate_order INTEGER NOT NULL,
    gate_id VARCHAR(64) NOT NULL,
    label VARCHAR(120) NOT NULL,
    status VARCHAR(16) NOT NULL,
    reason VARCHAR(300) NOT NULL,
    CONSTRAINT uq_release_gate_results_order UNIQUE (release_report_id, gate_order)
);

CREATE TABLE audit_events (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_id BIGINT REFERENCES users (id),
    project_id BIGINT REFERENCES projects (id),
    analysis_run_id BIGINT REFERENCES analysis_runs (id),
    event_type VARCHAR(64) NOT NULL,
    details VARCHAR(400),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX ix_audit_events_project ON audit_events (project_id, created_at DESC);
