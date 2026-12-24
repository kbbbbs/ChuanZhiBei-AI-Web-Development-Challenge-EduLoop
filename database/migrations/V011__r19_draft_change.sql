CREATE TABLE IF NOT EXISTS r19_draft_change (
    token VARCHAR(40) NOT NULL PRIMARY KEY,
    project_id BIGINT NOT NULL,
    owner_id INT NOT NULL,
    project_version INT NOT NULL,
    state VARCHAR(20) NOT NULL,
    changes_json LONGTEXT,
    error_message VARCHAR(500),
    expires_at TIMESTAMP NOT NULL
);
