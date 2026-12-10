-- Baseline migration for the Webhook Delivery & Monitoring Platform.
-- Enables pgcrypto for UUID generation if needed alongside application-generated UUIDs.
CREATE EXTENSION IF NOT EXISTS "pgcrypto";
