-- AlterTable
ALTER TABLE "family_members" ADD COLUMN     "updated_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP;

-- AlterTable
ALTER TABLE "messages" ADD COLUMN     "updated_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP;

-- CreateIndex
CREATE INDEX "family_members_family_id_updated_at_user_id_idx" ON "family_members"("family_id", "updated_at", "user_id");

-- CreateIndex
CREATE INDEX "messages_conversation_id_updated_at_id_idx" ON "messages"("conversation_id", "updated_at", "id");

-- Backfill: existing rows last changed when they were created.
UPDATE "family_members" SET "updated_at" = "joined_at";
UPDATE "messages" SET "updated_at" = "created_at";

-- updated_at is stamped by the database clock, the clock sync cursors are
-- measured on (SyncClock). Every INSERT is stamped, even when the writer sends
-- a value: Prisma fills @default(now()) from the API server's clock, and a
-- server running behind the database would put new rows behind cursors
-- already handed out, so clients would never receive them.
-- Every UPDATE moves the row past existing sync cursors (W3-B6), whichever
-- code path wrote it. An UPDATE that sets a new updated_at itself keeps it.
-- clock_timestamp() rather than now(), so a slow transaction does not stamp
-- rows with its start time.
CREATE FUNCTION "sync_touch_updated_at"() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'INSERT' THEN
    NEW."updated_at" := date_trunc('milliseconds', clock_timestamp());
  ELSIF NEW."updated_at" IS NOT DISTINCT FROM OLD."updated_at" THEN
    NEW."updated_at" := date_trunc('milliseconds', clock_timestamp());
  END IF;
  RETURN NEW;
END $$;

CREATE TRIGGER "family_members_sync_touch"
BEFORE INSERT OR UPDATE ON "family_members"
FOR EACH ROW EXECUTE FUNCTION "sync_touch_updated_at"();

CREATE TRIGGER "messages_sync_touch" BEFORE UPDATE ON "messages"
FOR EACH ROW EXECUTE FUNCTION "sync_touch_updated_at"();

-- A new message is stamped once by the database clock: created_at orders the
-- history and updated_at starts equal to it, whatever the writer sends.
CREATE FUNCTION "messages_stamp_insert"() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  NEW."created_at" := date_trunc('milliseconds', clock_timestamp());
  NEW."updated_at" := NEW."created_at";
  RETURN NEW;
END $$;

CREATE TRIGGER "messages_stamp_insert" BEFORE INSERT ON "messages"
FOR EACH ROW EXECUTE FUNCTION "messages_stamp_insert"();

-- A member's display name comes from the profile, so a rename touches every
-- membership of that profile.
CREATE FUNCTION "sync_touch_profile_memberships"() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  UPDATE "family_members"
  SET "updated_at" = date_trunc('milliseconds', clock_timestamp())
  WHERE "user_id" = NEW."id";
  RETURN NULL;
END $$;

CREATE TRIGGER "profiles_sync_touch_memberships"
AFTER UPDATE OF "display_name" ON "profiles"
FOR EACH ROW WHEN (OLD."display_name" IS DISTINCT FROM NEW."display_name")
EXECUTE FUNCTION "sync_touch_profile_memberships"();
