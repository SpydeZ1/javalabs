CREATE TABLE user_sessions (
    id UUID PRIMARY KEY,
    username VARCHAR(64) NOT NULL,
    device_id VARCHAR(255),
    access_token TEXT NOT NULL,
    refresh_token TEXT NOT NULL UNIQUE,
    access_token_expiry TIMESTAMP WITH TIME ZONE NOT NULL,
    refresh_token_expiry TIMESTAMP WITH TIME ZONE NOT NULL,
    status VARCHAR(32) NOT NULL,
    CONSTRAINT user_sessions_status_check CHECK (status IN ('ACTIVE', 'USED', 'REVOKED'))
);

CREATE INDEX user_sessions_username_idx ON user_sessions (username);

GRANT SELECT, INSERT, UPDATE ON user_sessions TO translation_app;
REVOKE DELETE ON user_sessions FROM translation_app;
