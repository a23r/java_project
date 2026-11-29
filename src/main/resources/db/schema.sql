-- ============================================================================
-- DonatikovAI MySQL 8.0 Schema (Role 3: MySQL Database & JDBC Repository)
-- Creates database `donatikovai_db` and tables `chat_sessions` & `messages`.
-- ============================================================================

CREATE DATABASE IF NOT EXISTS donatikovai_db
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

USE donatikovai_db;

CREATE TABLE IF NOT EXISTS chat_sessions (
    id INT AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(150) NOT NULL,
    model VARCHAR(120) NOT NULL DEFAULT 'openrouter/free',
    system_prompt TEXT,
    temperature DOUBLE NOT NULL DEFAULT 0.7,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS messages (
    id INT AUTO_INCREMENT PRIMARY KEY,
    session_id INT NOT NULL,
    role VARCHAR(20) NOT NULL,
    content MEDIUMTEXT NOT NULL,
    tokens INT DEFAULT 0,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_messages_session_created (session_id, created_at),
    CONSTRAINT fk_messages_session
        FOREIGN KEY (session_id) REFERENCES chat_sessions(id)
        ON DELETE CASCADE
);
