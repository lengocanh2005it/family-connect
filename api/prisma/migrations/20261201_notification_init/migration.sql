-- CreateEnum
CREATE TYPE "NotificationEventType" AS ENUM ('MEMBER_JOINED', 'COMMENT_ADDED', 'CHECKIN_CREATED', 'DM_RECEIVED', 'GROUP_MESSAGES');

-- CreateEnum
CREATE TYPE "NotificationEntityType" AS ENUM ('PROFILE', 'COMMENT', 'CHECKIN', 'MESSAGE', 'CONVERSATION');

-- CreateTable
CREATE TABLE "notifications" (
    "id" UUID NOT NULL,
    "recipient_id" UUID NOT NULL,
    "family_id" UUID NOT NULL,
    "event_type" "NotificationEventType" NOT NULL,
    "entity_type" "NotificationEntityType" NOT NULL,
    "entity_id" UUID NOT NULL,
    "parent_id" UUID,
    "actor_id" UUID,
    "count" INTEGER NOT NULL DEFAULT 1,
    "latest_at" TIMESTAMPTZ(6) NOT NULL,
    "read_at" TIMESTAMPTZ(6),
    "created_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "dedup_key" TEXT,

    CONSTRAINT "notifications_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE INDEX "notifications_recipient_id_latest_at_id_idx" ON "notifications"("recipient_id", "latest_at" DESC, "id" DESC);

-- CreateIndex
CREATE INDEX "notifications_family_id_idx" ON "notifications"("family_id");

-- CreateIndex
CREATE INDEX "notifications_entity_id_idx" ON "notifications"("entity_id");

-- CreateIndex
CREATE INDEX "notifications_parent_id_idx" ON "notifications"("parent_id");

-- CreateIndex
CREATE UNIQUE INDEX "notifications_recipient_id_dedup_key_key" ON "notifications"("recipient_id", "dedup_key");

-- AddForeignKey
ALTER TABLE "notifications" ADD CONSTRAINT "notifications_recipient_id_fkey" FOREIGN KEY ("recipient_id") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "notifications" ADD CONSTRAINT "notifications_actor_id_fkey" FOREIGN KEY ("actor_id") REFERENCES "profiles"("id") ON DELETE SET NULL ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "notifications" ADD CONSTRAINT "notifications_family_id_fkey" FOREIGN KEY ("family_id") REFERENCES "families"("id") ON DELETE CASCADE ON UPDATE CASCADE;
