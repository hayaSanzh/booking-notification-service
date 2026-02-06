-- V2__create_notification_attempts_table.sql
-- Table for tracking individual delivery attempts

CREATE TABLE notification_attempts (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    notification_id UUID NOT NULL REFERENCES notifications(id) ON DELETE CASCADE,
    attempt_number INT NOT NULL,
    status VARCHAR(20) NOT NULL,
    error TEXT,
    attempted_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Indexes
CREATE INDEX idx_notification_attempts_notification_id ON notification_attempts(notification_id);
CREATE INDEX idx_notification_attempts_attempted_at ON notification_attempts(attempted_at);

-- Unique constraint: one attempt number per notification
ALTER TABLE notification_attempts 
    ADD CONSTRAINT uq_notification_attempt UNIQUE (notification_id, attempt_number);

-- Comment
COMMENT ON TABLE notification_attempts IS 'Tracks individual delivery attempts for each notification';
