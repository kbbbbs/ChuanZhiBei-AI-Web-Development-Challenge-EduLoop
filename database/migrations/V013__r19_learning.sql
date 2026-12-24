CREATE TABLE IF NOT EXISTS r19_learning_progress (
    course_id INT NOT NULL, class_id INT NOT NULL, lesson_release_id VARCHAR(48) NOT NULL,
    activity_id VARCHAR(80) NOT NULL, activity_version INT NOT NULL, student_id INT NOT NULL,
    participated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, completed_at TIMESTAMP NULL,
    PRIMARY KEY (course_id, class_id, lesson_release_id, activity_id, activity_version, student_id)
);
CREATE TABLE IF NOT EXISTS r19_learning_receipt (
    student_id INT NOT NULL, event_id VARCHAR(80) NOT NULL, fingerprint VARCHAR(64) NOT NULL,
    completed BOOLEAN NOT NULL, correct BOOLEAN NULL,
    PRIMARY KEY (student_id, event_id)
);
CREATE TABLE IF NOT EXISTS r19_learning_attempt (
    sequence_no BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY, course_id INT NOT NULL, class_id INT NOT NULL,
    lesson_id INT NOT NULL, lesson_release_id VARCHAR(48) NOT NULL, activity_id VARCHAR(80) NOT NULL,
    activity_version INT NOT NULL, student_id INT NOT NULL, answer_json TEXT NOT NULL, correct BOOLEAN NOT NULL,
    accepted_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_r19_attempt_class (course_id, class_id, lesson_release_id, activity_id, activity_version, sequence_no),
    INDEX idx_r19_attempt_student (student_id, course_id, sequence_no)
);
