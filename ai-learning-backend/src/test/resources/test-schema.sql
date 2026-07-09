DROP TABLE IF EXISTS t_exam_answer;
DROP TABLE IF EXISTS t_exam_record;
DROP TABLE IF EXISTS t_exam_session;
DROP TABLE IF EXISTS t_exam_paper_question;
DROP TABLE IF EXISTS t_exam_paper;
DROP TABLE IF EXISTS t_agent_pending_action;
DROP TABLE IF EXISTS t_operation_log;
DROP TABLE IF EXISTS t_question;
DROP TABLE IF EXISTS t_homework_submit;
DROP TABLE IF EXISTS t_homework;
DROP TABLE IF EXISTS t_class_student;
DROP TABLE IF EXISTS t_teaching_class;
DROP TABLE IF EXISTS t_course;
DROP TABLE IF EXISTS t_course_category;
DROP TABLE IF EXISTS t_user_role;
DROP TABLE IF EXISTS t_user;
DROP TABLE IF EXISTS t_role;

CREATE TABLE t_role (
    id INT AUTO_INCREMENT PRIMARY KEY,
    role_name VARCHAR(50),
    role_code VARCHAR(50),
    create_time DATETIME
);

CREATE TABLE t_user (
    id INT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(50),
    password VARCHAR(100),
    nickname VARCHAR(50),
    email VARCHAR(100),
    phone VARCHAR(20),
    avatar VARCHAR(255),
    status TINYINT,
    create_time DATETIME,
    update_time DATETIME
);

CREATE TABLE t_user_role (
    id INT AUTO_INCREMENT PRIMARY KEY,
    user_id INT,
    role_id INT
);

CREATE TABLE t_course_category (
    id INT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(50),
    description VARCHAR(255),
    sort_order INT,
    create_time DATETIME,
    update_time DATETIME
);

CREATE TABLE t_course (
    id INT AUTO_INCREMENT PRIMARY KEY,
    category_id INT,
    teacher_id INT,
    title VARCHAR(200),
    description TEXT,
    cover VARCHAR(255),
    cover_url VARCHAR(255),
    teacher VARCHAR(100),
    difficulty VARCHAR(20),
    student_count INT,
    view_count INT,
    rating DECIMAL(2,1),
    status TINYINT,
    created_at DATETIME,
    updated_at DATETIME
);

CREATE TABLE t_teaching_class (
    id INT AUTO_INCREMENT PRIMARY KEY,
    course_id INT,
    teacher_id INT,
    class_name VARCHAR(100),
    semester VARCHAR(50),
    description VARCHAR(255),
    status TINYINT,
    create_time DATETIME,
    update_time DATETIME
);

CREATE TABLE t_class_student (
    id INT AUTO_INCREMENT PRIMARY KEY,
    class_id INT,
    student_id INT,
    join_time DATETIME,
    status TINYINT
);

CREATE TABLE t_homework (
    id INT AUTO_INCREMENT PRIMARY KEY,
    class_id INT,
    teacher_id INT,
    title VARCHAR(100) NOT NULL,
    content TEXT,
    attachment_url VARCHAR(255),
    full_score DECIMAL(10,2),
    start_time DATETIME,
    deadline DATETIME,
    status TINYINT,
    create_time DATETIME,
    update_time DATETIME
);

CREATE TABLE t_homework_submit (
    id INT AUTO_INCREMENT PRIMARY KEY,
    homework_id INT,
    student_id INT,
    submit_content TEXT,
    attachment_url VARCHAR(255),
    submit_time DATETIME,
    score DECIMAL(10,2),
    feedback TEXT,
    grade_status TINYINT,
    grader_id INT,
    grade_time DATETIME,
    create_time DATETIME,
    update_time DATETIME
);

CREATE TABLE t_question (
    id INT AUTO_INCREMENT PRIMARY KEY,
    course_id INT,
    teacher_id INT,
    question_type VARCHAR(30) NOT NULL,
    title TEXT NOT NULL,
    options TEXT,
    answer TEXT,
    analysis TEXT,
    knowledge_point VARCHAR(200),
    difficulty TINYINT,
    score DECIMAL(10,2),
    status TINYINT,
    create_time DATETIME,
    update_time DATETIME
);

CREATE TABLE t_exam_paper (
    id INT AUTO_INCREMENT PRIMARY KEY,
    course_id INT,
    teacher_id INT,
    title VARCHAR(100) NOT NULL,
    description VARCHAR(255),
    total_score DECIMAL(10,2),
    duration_minutes INT,
    status TINYINT,
    create_time DATETIME,
    update_time DATETIME
);

CREATE TABLE t_exam_paper_question (
    id INT AUTO_INCREMENT PRIMARY KEY,
    paper_id INT NOT NULL,
    question_id INT NOT NULL,
    score DECIMAL(10,2),
    sort_order INT,
    required_answer TINYINT
);

CREATE TABLE t_exam_session (
    id INT AUTO_INCREMENT PRIMARY KEY,
    class_id INT,
    paper_id INT NOT NULL,
    teacher_id INT,
    title VARCHAR(100) NOT NULL,
    description VARCHAR(255),
    start_time DATETIME,
    end_time DATETIME,
    duration INT,
    status TINYINT,
    create_time DATETIME,
    update_time DATETIME
);

CREATE TABLE t_exam_record (
    id INT AUTO_INCREMENT PRIMARY KEY,
    exam_session_id INT NOT NULL,
    student_id INT,
    candidate_id VARCHAR(64),
    start_time DATETIME,
    submit_time DATETIME,
    total_score DECIMAL(10,2),
    objective_score DECIMAL(10,2),
    subjective_score DECIMAL(10,2),
    status TINYINT,
    comment VARCHAR(255),
    create_time DATETIME,
    update_time DATETIME
);

CREATE TABLE t_exam_answer (
    id INT AUTO_INCREMENT PRIMARY KEY,
    exam_record_id INT NOT NULL,
    question_id INT NOT NULL,
    paper_question_id INT,
    student_answer TEXT,
    correct_answer TEXT,
    score DECIMAL(10,2),
    is_correct TINYINT,
    grade_status TINYINT,
    grader_id INT,
    grade_time DATETIME,
    comment VARCHAR(255)
);

CREATE TABLE t_operation_log (
    id INT AUTO_INCREMENT PRIMARY KEY,
    user_id INT,
    operation VARCHAR(100),
    method VARCHAR(20),
    url VARCHAR(255),
    params TEXT,
    ip VARCHAR(64),
    create_time DATETIME
);

CREATE TABLE t_agent_pending_action (
    action_id VARCHAR(64) PRIMARY KEY,
    action_code VARCHAR(100) NOT NULL,
    created_by INT,
    parameters_json TEXT,
    created_at DATETIME NOT NULL,
    expires_at DATETIME NOT NULL
);
