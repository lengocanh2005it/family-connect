-- Expand phase for owner-scoped POST /shares commandId idempotency (#261;
-- docs/contracts/idempotency.md rule 2). The previous server version keeps
-- working unchanged against the migrated database: the legacy global unique
-- index on command_id stays in place, and rows the previous server inserts
-- simply leave owner_command_id NULL. New servers dual-write both columns.
-- A later contract migration drops the legacy global index once every older
-- server version has been retired. That migration must first backfill any
-- owner_command_id left NULL by previous-version inserts during this window
-- (owner_command_id = command_id), or delayed retries of those tombstones
-- would stop matching once lookups become owner-scoped.
ALTER TABLE "location_shares" ADD COLUMN "owner_command_id" TEXT;

UPDATE "location_shares"
SET "owner_command_id" = "command_id"
WHERE "owner_command_id" IS NULL;

CREATE UNIQUE INDEX "location_shares_owner_user_id_owner_command_id_key"
ON "location_shares"("owner_user_id", "owner_command_id");
