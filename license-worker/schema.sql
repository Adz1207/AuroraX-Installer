-- AuroraX Installer Subscription & Member Access License Schema (Cloudflare D1 / SQLite)

CREATE TABLE IF NOT EXISTS licenses (
    key_code TEXT PRIMARY KEY,
    status TEXT NOT NULL DEFAULT 'active', -- 'active' | 'revoked'
    tier TEXT NOT NULL DEFAULT 'paid',     -- 'paid' | 'member'
    telegram_user_id TEXT,
    duration_days INTEGER NOT NULL,
    expires_at INTEGER NOT NULL,           -- UTC epoch milliseconds
    active_device_id TEXT,
    active_device_name TEXT,
    session_id TEXT,
    switch_count INTEGER NOT NULL DEFAULT 0,
    note TEXT NOT NULL DEFAULT '',
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL,
    last_seen_at INTEGER
);

CREATE INDEX IF NOT EXISTS idx_licenses_status_expires ON licenses(status, expires_at);
CREATE INDEX IF NOT EXISTS idx_licenses_created_at ON licenses(created_at DESC);
CREATE UNIQUE INDEX IF NOT EXISTS idx_licenses_tg_member ON licenses(telegram_user_id) WHERE telegram_user_id IS NOT NULL;
