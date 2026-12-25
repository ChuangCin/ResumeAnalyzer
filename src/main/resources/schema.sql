CREATE TABLE IF NOT EXISTS `user` (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(255),
    password VARCHAR(255),
    email VARCHAR(255),
    create_time DATETIME,
    role VARCHAR(255),
    phone VARCHAR(255),
    company_info_id BIGINT,
    avatar VARCHAR(255)
);

CREATE TABLE IF NOT EXISTS job (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    job_name VARCHAR(255),
    job_category VARCHAR(255),
    company VARCHAR(255),
    city VARCHAR(255),
    salary_min INT,
    salary_max INT,
    education VARCHAR(255),
    experience VARCHAR(255),
    skills TEXT,
    description TEXT,
    requirement TEXT,
    owner_id BIGINT,
    create_time DATETIME
);

CREATE TABLE IF NOT EXISTS resume (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT,
    file_name VARCHAR(255),
    file_path VARCHAR(255),
    file_url VARCHAR(255),
    upload_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    content LONGTEXT,
    file_hash VARCHAR(255),
    content_type VARCHAR(255),
    status VARCHAR(255),
    error_msg VARCHAR(1000),
    skills VARCHAR(255),
    education VARCHAR(255),
    experience VARCHAR(255)
);

CREATE TABLE IF NOT EXISTS analysis_result (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    resume_id BIGINT,
    job_id BIGINT,
    summary VARCHAR(2000),
    highlights VARCHAR(2000),
    score INT,
    skill_score INT,
    experience_score INT,
    structure_score INT,
    expression_score INT,
    completeness_score INT,
    suggestions VARCHAR(5000),
    create_time DATETIME
);

CREATE TABLE IF NOT EXISTS match_result (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    resume_id BIGINT,
    job_id BIGINT,
    report TEXT,
    expected_salary INT,
    preferred_city VARCHAR(255),
    salary_priority VARCHAR(255),
    city_priority VARCHAR(255),
    salary_match_score INT,
    city_match_score INT,
    final_score INT,
    vector_similarity DOUBLE,
    skill_match_score INT,
    hard_requirement_score INT,
    candidate_score INT,
    create_time DATETIME
);

CREATE TABLE IF NOT EXISTS knowledge_doc (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT,
    file_name VARCHAR(255),
    format VARCHAR(255),
    file_path VARCHAR(255),
    file_hash VARCHAR(255),
    content_type VARCHAR(255),
    status VARCHAR(255),
    error_msg VARCHAR(1000),
    chunk_count INT,
    upload_time DATETIME(6)
);

CREATE TABLE IF NOT EXISTS knowledge_chunk (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    knowledge_doc_id BIGINT,
    user_id BIGINT,
    content TEXT,
    sort_order INT
);

CREATE TABLE IF NOT EXISTS message (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    sender_id BIGINT NOT NULL,
    receiver_id BIGINT NOT NULL,
    title VARCHAR(255),
    content TEXT,
    job_id BIGINT,
    resume_id BIGINT,
    type VARCHAR(255),
    status VARCHAR(255),
    sender_deleted BOOLEAN DEFAULT FALSE,
    receiver_deleted BOOLEAN DEFAULT FALSE,
    create_time DATETIME(6)
);

CREATE TABLE IF NOT EXISTS company_info (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    company_name VARCHAR(255) NOT NULL,
    company_logo VARCHAR(500),
    company_code VARCHAR(100),
    industry VARCHAR(100),
    company_size VARCHAR(50),
    city VARCHAR(100),
    address VARCHAR(255),
    website VARCHAR(255),
    company_desc TEXT,
    hr_name VARCHAR(100),
    hr_phone VARCHAR(50),
    hr_email VARCHAR(100),
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS maintenance_confirmation (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    item_key VARCHAR(80) NOT NULL,
    label VARCHAR(120) NOT NULL,
    issue_count BIGINT NOT NULL,
    confirmed_by BIGINT NOT NULL,
    confirmed_at DATETIME NOT NULL,
    note VARCHAR(500)
);
