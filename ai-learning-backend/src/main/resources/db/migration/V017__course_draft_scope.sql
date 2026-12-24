-- The teacher's intended scope belongs to this saved revision, not to a teaching class.
CREATE TABLE IF NOT EXISTS r19_course_draft_scope (
    project_id BIGINT PRIMARY KEY,
    project_version INT NOT NULL,
    whole_course BOOLEAN NOT NULL
);
