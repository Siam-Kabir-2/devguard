-- Projects and reviewer grants (issue #5).
-- Requires the users table from V2 (issue #2). Rebase on develop after V2 is merged and
-- confirm the next free migration number with Siam before pushing.
CREATE TABLE projects (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    owner_id BIGINT NOT NULL REFERENCES users (id),
    repository_owner VARCHAR(39) NOT NULL,
    repository_name VARCHAR(100) NOT NULL,
    display_name VARCHAR(120) NOT NULL,
    description VARCHAR(500),
    archived BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_projects_owner_repository UNIQUE (owner_id, repository_owner, repository_name)
);

CREATE INDEX ix_projects_owner ON projects (owner_id);

CREATE TABLE project_reviewers (
    project_id BIGINT NOT NULL REFERENCES projects (id),
    user_id BIGINT NOT NULL REFERENCES users (id),
    granted_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (project_id, user_id)
);

CREATE INDEX ix_project_reviewers_user ON project_reviewers (user_id);
