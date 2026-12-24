CREATE TABLE IF NOT EXISTS assessment_paper_version (
    kind VARCHAR(16) NOT NULL,
    paper_id INT NOT NULL,
    source_paper_id INT,
    course_id INT NOT NULL,
    teacher_id INT NOT NULL,
    state VARCHAR(24) NOT NULL,
    total_score DECIMAL(12,2) NOT NULL,
    body_json LONGTEXT NOT NULL,
    note VARCHAR(255),
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY(kind, paper_id)
);
