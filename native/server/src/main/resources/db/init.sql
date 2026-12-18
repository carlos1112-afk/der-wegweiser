-- Welle 1 schema stub — no business tables yet.
CREATE EXTENSION IF NOT EXISTS postgis;

-- Placeholder ownership marker for future migrations.
CREATE TABLE IF NOT EXISTS schema_meta (
    key text PRIMARY KEY,
    value text NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now()
);

INSERT INTO schema_meta(key, value)
VALUES ('wave', 'W1'), ('app', 'wegweiser-native')
ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, updated_at = now();
