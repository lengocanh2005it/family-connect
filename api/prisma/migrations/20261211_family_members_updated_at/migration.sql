-- Cursor sync (W3-B6, docs/contracts/sync.md): the member change stream is
-- read in (updated_at, user_id) order, so family_members needs an updated_at
-- that moves whenever what GET /families/:id/members shows changes: the role,
-- the status (leave/remove is the tombstone) or the profile's display name.

-- AlterTable
ALTER TABLE "family_members" ADD COLUMN "updated_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP;

-- Backfill: existing rows last changed when they were created.
UPDATE "family_members" SET "updated_at" = "joined_at";

-- CreateIndex
CREATE INDEX "family_members_family_id_updated_at_user_id_idx" ON "family_members"("family_id", "updated_at", "user_id");

-- Stamps updated_at from the database clock (the clock the sync settle window
-- is measured on), whichever code path writes the row, so no caller can
-- forget it or stamp it from a skewed API clock. clock_timestamp() rather
-- than now(), so a long transaction does not stamp rows with its start time.
-- CREATE OR REPLACE with the same body in every migration that uses it, so
-- those migrations do not depend on each other's order.
CREATE OR REPLACE FUNCTION "sync_touch_updated_at"() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  NEW."updated_at" := date_trunc('milliseconds', clock_timestamp());
  RETURN NEW;
END $$;

-- Only the columns the member DTO shows: a status text or emoji change does
-- not resend the member to every device.
CREATE TRIGGER "family_members_sync_touch"
BEFORE INSERT OR UPDATE OF "role", "status" ON "family_members"
FOR EACH ROW EXECUTE FUNCTION "sync_touch_updated_at"();

-- The display name comes from the profile, so a rename is a change of every
-- ACTIVE membership of that profile. Inactive ones stay untouched, so a
-- former family never hears about the rename (and the tombstone time stays
-- the time the member left).
CREATE FUNCTION "sync_touch_profile_memberships"() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  UPDATE "family_members" SET "status" = "status"
  WHERE "user_id" = NEW."id" AND "status" = 'ACTIVE';
  RETURN NULL;
END $$;

CREATE TRIGGER "profiles_sync_touch_memberships"
AFTER UPDATE OF "display_name" ON "profiles"
FOR EACH ROW WHEN (OLD."display_name" IS DISTINCT FROM NEW."display_name")
EXECUTE FUNCTION "sync_touch_profile_memberships"();
