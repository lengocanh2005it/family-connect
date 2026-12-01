-- commandId is scoped to its owner (docs/contracts/idempotency.md rule 2), so
-- one user cannot block another user's POST /shares by taking the key first.
-- The new unique index leads with owner_user_id, so it replaces the plain one.
DROP INDEX "location_shares_command_id_key";

DROP INDEX "location_shares_owner_user_id_idx";

CREATE UNIQUE INDEX "location_shares_owner_user_id_command_id_key" ON "location_shares"("owner_user_id", "command_id");
