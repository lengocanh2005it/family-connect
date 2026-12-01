-- AlterTable
ALTER TABLE "notifications" ADD COLUMN     "deleted_at" TIMESTAMPTZ(6),
ADD COLUMN     "updated_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP;

-- CreateIndex
CREATE INDEX "notifications_recipient_id_updated_at_id_idx" ON "notifications"("recipient_id", "updated_at", "id");

-- Backfill: an existing row last changed at its latest event or its read.
UPDATE "notifications"
SET "updated_at" = date_trunc('milliseconds', GREATEST("created_at", "latest_at", COALESCE("read_at", "latest_at")));

-- Every INSERT is stamped by the database clock, the clock sync cursors are
-- measured on, whatever the writer sends (Prisma fills @default(now()) from
-- the API server's clock). Every UPDATE (a collapse bump, a read, a soft
-- delete) moves the row past existing sync cursors (W3-B6). Same rule as
-- "sync_touch_updated_at" in 20261201_sync_updated_at, defined again here
-- because this migration sorts before that one and must not depend on it.
CREATE FUNCTION "notifications_sync_touch"() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'INSERT' THEN
    NEW."updated_at" := date_trunc('milliseconds', clock_timestamp());
  ELSIF NEW."updated_at" IS NOT DISTINCT FROM OLD."updated_at" THEN
    NEW."updated_at" := date_trunc('milliseconds', clock_timestamp());
  END IF;
  RETURN NEW;
END $$;

CREATE TRIGGER "notifications_sync_touch"
BEFORE INSERT OR UPDATE ON "notifications"
FOR EACH ROW EXECUTE FUNCTION "notifications_sync_touch"();

-- The inbox hides the rows of a family the recipient is no longer an active
-- member of. A membership status change (leave, kick, rejoin) touches those
-- rows, so sync sends them as tombstones (or as changes again on rejoin).
CREATE FUNCTION "notifications_sync_touch_membership"() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  UPDATE "notifications"
  SET "updated_at" = date_trunc('milliseconds', clock_timestamp())
  WHERE "recipient_id" = NEW."user_id" AND "family_id" = NEW."family_id";
  RETURN NULL;
END $$;

CREATE TRIGGER "family_members_notifications_sync_touch"
AFTER UPDATE OF "status" ON "family_members"
FOR EACH ROW WHEN (OLD."status" IS DISTINCT FROM NEW."status")
EXECUTE FUNCTION "notifications_sync_touch_membership"();
