CREATE TABLE IF NOT EXISTS r19_preparation_save (
    project_id BIGINT PRIMARY KEY,
    draft_name VARCHAR(100) NOT NULL,
    project_version INT NOT NULL,
    lesson_revisions LONGTEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS r19_release_name (
    release_id VARCHAR(48) PRIMARY KEY,
    draft_name VARCHAR(100) NOT NULL
);
