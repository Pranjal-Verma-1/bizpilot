CREATE TABLE gemini_daily_usage (
    usage_date DATE PRIMARY KEY,
    request_count INTEGER NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT chk_gemini_daily_usage_non_negative CHECK (request_count >= 0)
);
