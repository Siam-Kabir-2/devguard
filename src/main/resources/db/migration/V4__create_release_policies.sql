-- Release policies and project policy assignments (issue #9).
CREATE TABLE release_policies (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    version INTEGER NOT NULL CHECK (version >= 1),
    max_critical_vulnerabilities INTEGER NOT NULL CHECK (max_critical_vulnerabilities >= 0),
    max_high_vulnerabilities INTEGER NOT NULL CHECK (max_high_vulnerabilities >= 0),
    max_major_quality_issues INTEGER NOT NULL CHECK (max_major_quality_issues >= 0),
    max_total_quality_issues INTEGER NOT NULL CHECK (max_total_quality_issues >= 0),
    require_successful_ci BOOLEAN NOT NULL DEFAULT TRUE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    is_default BOOLEAN NOT NULL DEFAULT FALSE,
    created_by BIGINT REFERENCES users (id),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_release_policies_name_version UNIQUE (name, version)
);

CREATE UNIQUE INDEX uq_release_policies_default ON release_policies (is_default) WHERE is_default;
CREATE INDEX ix_release_policies_active ON release_policies (active, id);

INSERT INTO release_policies (
    name,
    version,
    max_critical_vulnerabilities,
    max_high_vulnerabilities,
    max_major_quality_issues,
    max_total_quality_issues,
    require_successful_ci,
    active,
    is_default
) VALUES (
    'Default Release Policy',
    1,
    0,
    2,
    5,
    10,
    TRUE,
    TRUE,
    TRUE
);

CREATE TABLE project_policy_assignments (
    project_id BIGINT PRIMARY KEY REFERENCES projects (id),
    policy_id BIGINT NOT NULL REFERENCES release_policies (id),
    assigned_by BIGINT REFERENCES users (id),
    assigned_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX ix_project_policy_assignments_policy ON project_policy_assignments (policy_id);
