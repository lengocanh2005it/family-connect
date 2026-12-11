-- Cursor sync (W3-B6, docs/contracts/sync.md) for moments and notifications.

-- Same function and body as 20261211_family_members_updated_at (CREATE OR
-- REPLACE, so this migration does not depend on that one): stamps updated_at
-- from the database clock on every write path.
CREATE OR REPLACE FUNCTION "sync_touch_updated_at"() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  NEW."updated_at" := date_trunc('milliseconds', clock_timestamp());
  RETURN NEW;
END $$;

-- ---------------------------------------------------------------------------
-- Membership start. A sync cursor is unsigned, so its position can be rewound
-- to before the caller joined. The family-scoped streams (members, messages,
-- moments) therefore never send a deletion older than the caller's current
-- membership: active_since is the join, or the last rejoin.
-- ---------------------------------------------------------------------------

-- AlterTable
ALTER TABLE "family_members" ADD COLUMN "active_since" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP;

-- Backfill: the join time is the best record of earlier memberships.
UPDATE "family_members" SET "active_since" = "joined_at";

CREATE FUNCTION "sync_stamp_active_since"() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'INSERT'
     OR (NEW."status" = 'ACTIVE' AND OLD."status" IS DISTINCT FROM NEW."status") THEN
    NEW."active_since" := date_trunc('milliseconds', clock_timestamp());
  END IF;
  RETURN NEW;
END $$;

CREATE TRIGGER "family_members_sync_active_since"
BEFORE INSERT OR UPDATE OF "status" ON "family_members"
FOR EACH ROW EXECUTE FUNCTION "sync_stamp_active_since"();

-- ---------------------------------------------------------------------------
-- Moments: stream moments:<familyId>, read in (updated_at, id) order.
-- ---------------------------------------------------------------------------

-- Millisecond precision, so a cursor built from a JS Date matches exactly.
ALTER TABLE "moments" ALTER COLUMN "updated_at" SET DATA TYPE TIMESTAMPTZ(3);

-- CreateIndex
CREATE INDEX "moments_family_id_updated_at_id_idx" ON "moments"("family_id", "updated_at", "id");

-- Every column of a moment is content the client caches. The trigger wins
-- over the value the API sends, so the stamp is always the database clock.
CREATE TRIGGER "moments_sync_touch"
BEFORE INSERT OR UPDATE ON "moments"
FOR EACH ROW EXECUTE FUNCTION "sync_touch_updated_at"();

-- The moment DTO shows the number of live comments, so a new comment and a
-- comment soft delete are changes of the moment.
CREATE FUNCTION "sync_touch_comment_moment"() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  UPDATE "moments" SET "updated_at" = "updated_at" WHERE "id" = NEW."moment_id";
  RETURN NULL;
END $$;

CREATE TRIGGER "moment_comments_sync_touch_moment_insert"
AFTER INSERT ON "moment_comments"
FOR EACH ROW EXECUTE FUNCTION "sync_touch_comment_moment"();

CREATE TRIGGER "moment_comments_sync_touch_moment_delete"
AFTER UPDATE OF "deleted_at" ON "moment_comments"
FOR EACH ROW WHEN (OLD."deleted_at" IS DISTINCT FROM NEW."deleted_at")
EXECUTE FUNCTION "sync_touch_comment_moment"();

-- ---------------------------------------------------------------------------
-- Notifications: stream notifications:<recipientId>, read in (updated_at, id)
-- order. A row the inbox no longer lists is sent as a tombstone, so every
-- event that changes what the inbox lists must move updated_at.
-- ---------------------------------------------------------------------------

-- AlterTable
ALTER TABLE "notifications"
  ADD COLUMN "updated_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  ADD COLUMN "deleted_at" TIMESTAMPTZ(6);

-- Backfill: existing rows last changed when they were read or last collapsed.
UPDATE "notifications"
SET "updated_at" = GREATEST("created_at", "latest_at", COALESCE("read_at", "created_at"));

-- CreateIndex
CREATE INDEX "notifications_recipient_id_updated_at_id_idx" ON "notifications"("recipient_id", "updated_at", "id");

-- Every column of a notification is content the client caches (count,
-- latest_at, actor, read_at), and deleted_at is its tombstone.
CREATE TRIGGER "notifications_sync_touch"
BEFORE INSERT OR UPDATE ON "notifications"
FOR EACH ROW EXECUTE FUNCTION "sync_touch_updated_at"();

-- The inbox hides a notification whose comment, moment or message was soft
-- deleted (it reads those tables), so that soft delete is a change of the
-- notification: entity_id is the comment or message, parent_id the moment.
-- Only for recipients who are active members: a member who left already has
-- the tombstone, and must not learn what is deleted there afterwards. If
-- they rejoin, the membership trigger below touches all their rows.
CREATE FUNCTION "sync_touch_entity_notifications"() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  UPDATE "notifications" AS n SET "updated_at" = n."updated_at"
  WHERE (n."entity_id" = NEW."id" OR n."parent_id" = NEW."id")
    AND EXISTS (
      SELECT 1 FROM "family_members" AS fm
      WHERE fm."family_id" = n."family_id" AND fm."user_id" = n."recipient_id"
        AND fm."status" = 'ACTIVE');
  RETURN NULL;
END $$;

CREATE TRIGGER "moment_comments_sync_touch_notifications"
AFTER UPDATE OF "deleted_at" ON "moment_comments"
FOR EACH ROW WHEN (OLD."deleted_at" IS DISTINCT FROM NEW."deleted_at")
EXECUTE FUNCTION "sync_touch_entity_notifications"();

CREATE TRIGGER "moments_sync_touch_notifications"
AFTER UPDATE OF "deleted_at" ON "moments"
FOR EACH ROW WHEN (OLD."deleted_at" IS DISTINCT FROM NEW."deleted_at")
EXECUTE FUNCTION "sync_touch_entity_notifications"();

CREATE TRIGGER "messages_sync_touch_notifications"
AFTER UPDATE OF "deleted_at" ON "messages"
FOR EACH ROW WHEN (OLD."deleted_at" IS DISTINCT FROM NEW."deleted_at")
EXECUTE FUNCTION "sync_touch_entity_notifications"();

-- The inbox hides the rows of a family the recipient is not an active member
-- of, so a leave, a remove and a rejoin are changes of all their rows in that
-- family. A leave also archives their DMs (left_at) in the same transaction,
-- so this covers the DM rule too. The WHEN keeps the profile rename touch of
-- 20261211_family_members_updated_at (status = status) from firing this.
CREATE FUNCTION "sync_touch_member_notifications"() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  UPDATE "notifications" SET "updated_at" = "updated_at"
  WHERE "recipient_id" = NEW."user_id" AND "family_id" = NEW."family_id";
  RETURN NULL;
END $$;

CREATE TRIGGER "family_members_sync_touch_notifications"
AFTER UPDATE OF "status" ON "family_members"
FOR EACH ROW WHEN (OLD."status" IS DISTINCT FROM NEW."status")
EXECUTE FUNCTION "sync_touch_member_notifications"();
