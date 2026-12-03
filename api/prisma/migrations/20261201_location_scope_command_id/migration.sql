-- Expand phase for owner-scoped commandId idempotency.
-- Keep the legacy global key and index so the previous server can still read
-- and write this table during the compatibility window.
ALTER TABLE "location_shares" ADD COLUMN "owner_command_id" TEXT;

UPDATE "location_shares"
SET "owner_command_id" = "command_id"
WHERE "owner_command_id" IS NULL;

CREATE UNIQUE INDEX "location_shares_owner_user_id_owner_command_id_key"
ON "location_shares"("owner_user_id", "owner_command_id");
