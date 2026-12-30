-- Lumen Cloud migration 002 (Launcher 1.0.8):
-- Adds owner announcements table and version/updated_at tracking for updatable Lumen Share packs.
-- Apply once to an existing remote Cloudflare D1 database:
--   npx wrangler d1 execute lumen-cloud-db --remote --file=./migrations/002_1_0_8.sql

CREATE TABLE IF NOT EXISTS announcements (
    id TEXT PRIMARY KEY,
    title TEXT NOT NULL,
    body TEXT NOT NULL,
    cta_label TEXT,
    cta_url TEXT,
    is_active INTEGER NOT NULL DEFAULT 1,
    created_by TEXT NOT NULL,
    created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_announcements_active_created
    ON announcements(is_active, created_at DESC);

ALTER TABLE shared_modpacks ADD COLUMN version INTEGER NOT NULL DEFAULT 1;
ALTER TABLE shared_modpacks ADD COLUMN updated_at TEXT;
