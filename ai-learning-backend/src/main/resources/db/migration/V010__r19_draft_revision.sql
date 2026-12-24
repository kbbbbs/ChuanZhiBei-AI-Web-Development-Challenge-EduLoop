CREATE TABLE IF NOT EXISTS r19_draft_revision (
    project_id BIGINT NOT NULL,
    lesson_key VARCHAR(160) NOT NULL,
    revision_no INT NOT NULL,
    draft_json LONGTEXT NOT NULL,
    error_message VARCHAR(500),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (project_id, lesson_key, revision_no)
);
