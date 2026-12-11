-- Cursor sync (W3-B6, docs/contracts/sync.md): the message change stream is
-- read in (updated_at, id) order, so messages needs an updated_at that moves
-- on every change, a soft delete (deleted_at) included.

-- AlterTable
ALTER TABLE "messages" ADD COLUMN "updated_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP;

-- Backfill: existing rows last changed when they were created.
UPDATE "messages" SET "updated_at" = "created_at";

-- CreateIndex
CREATE INDEX "messages_conversation_id_updated_at_id_idx" ON "messages"("conversation_id", "updated_at", "id");

-- Same function and body as 20261211_family_members_updated_at (CREATE OR
-- REPLACE, so neither migration depends on the other's order): stamps
-- updated_at from the database clock on every write path.
CREATE OR REPLACE FUNCTION "sync_touch_updated_at"() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  NEW."updated_at" := date_trunc('milliseconds', clock_timestamp());
  RETURN NEW;
END $$;

-- Every column of a message is content the client caches.
CREATE TRIGGER "messages_sync_touch"
BEFORE INSERT OR UPDATE ON "messages"
FOR EACH ROW EXECUTE FUNCTION "sync_touch_updated_at"();
