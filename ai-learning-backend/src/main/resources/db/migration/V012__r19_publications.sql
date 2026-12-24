CREATE TABLE IF NOT EXISTS r19_course_release (
    id VARCHAR(48) PRIMARY KEY, course_id INT NOT NULL, project_id BIGINT, parent_id VARCHAR(48),
    state VARCHAR(16) NOT NULL, draft_key VARCHAR(64), created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE IF NOT EXISTS r19_lesson_release (
    id VARCHAR(48) PRIMARY KEY, lesson_id INT NOT NULL, fingerprint VARCHAR(64) NOT NULL,
    lesson_json LONGTEXT NOT NULL, UNIQUE (lesson_id, fingerprint)
);
CREATE TABLE IF NOT EXISTS r19_release_lesson (
    course_release_id VARCHAR(48) NOT NULL, lesson_id INT NOT NULL, lesson_release_id VARCHAR(48) NOT NULL,
    position_no INT NOT NULL, PRIMARY KEY (course_release_id, lesson_id)
);
CREATE TABLE IF NOT EXISTS r19_course_head (
    course_id INT PRIMARY KEY, release_id VARCHAR(48) NOT NULL
);
CREATE TABLE IF NOT EXISTS r19_preparation_course (
    project_id BIGINT PRIMARY KEY, course_id INT NOT NULL
);
CREATE TABLE IF NOT EXISTS r19_preparation_chapter_link (
    project_id BIGINT NOT NULL, chapter_key VARCHAR(160) NOT NULL, chapter_id INT NOT NULL UNIQUE,
    PRIMARY KEY (project_id, chapter_key)
);
CREATE TABLE IF NOT EXISTS r19_preparation_lesson_link (
    project_id BIGINT NOT NULL, lesson_key VARCHAR(160) NOT NULL, lesson_id INT NOT NULL,
    new_anchor BOOLEAN NOT NULL, PRIMARY KEY (project_id, lesson_key), UNIQUE (project_id, lesson_id)
);
CREATE TABLE IF NOT EXISTS r19_class_release (
    course_id INT NOT NULL, class_id INT NOT NULL, release_id VARCHAR(48) NOT NULL,
    pointer_version INT NOT NULL, period_id VARCHAR(48) NOT NULL, PRIMARY KEY (course_id, class_id)
);
CREATE TABLE IF NOT EXISTS r19_publication_period (
    id VARCHAR(48) PRIMARY KEY, course_id INT NOT NULL, class_id INT NOT NULL, release_id VARCHAR(48) NOT NULL,
    pointer_version INT NOT NULL, opened_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, closed_at TIMESTAMP NULL,
    UNIQUE (course_id, class_id, pointer_version)
);
CREATE TABLE IF NOT EXISTS r19_period_student (
    period_id VARCHAR(48) NOT NULL, student_id INT NOT NULL, PRIMARY KEY (period_id, student_id)
);
CREATE TABLE IF NOT EXISTS r19_release_preview (
    token VARCHAR(48) PRIMARY KEY, owner_id INT NOT NULL, scope_key VARCHAR(65) NOT NULL,
    payload_json LONGTEXT NOT NULL, expires_at TIMESTAMP NOT NULL
);
CREATE TABLE IF NOT EXISTS r19_release_command (
    owner_id INT NOT NULL, scope_key VARCHAR(65) NOT NULL, request_key VARCHAR(80) NOT NULL,
    fingerprint VARCHAR(64) NOT NULL, result_json LONGTEXT NOT NULL, PRIMARY KEY (owner_id, scope_key, request_key)
);
