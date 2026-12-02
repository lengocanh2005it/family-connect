-- CreateEnum
CREATE TYPE "ConversationType" AS ENUM ('GROUP', 'DIRECT');

-- CreateEnum
CREATE TYPE "MessageType" AS ENUM ('TEXT', 'PHOTO', 'LOCATION');

-- CreateTable
CREATE TABLE "conversations" (
    "id" UUID NOT NULL,
    "family_id" UUID NOT NULL,
    "type" "ConversationType" NOT NULL,
    "group_family_id" UUID,
    "direct_pair_key" TEXT,
    "created_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "conversations_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "conversation_members" (
    "conversation_id" UUID NOT NULL,
    "user_id" UUID NOT NULL,
    "joined_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "left_at" TIMESTAMPTZ(6),

    CONSTRAINT "conversation_members_pkey" PRIMARY KEY ("conversation_id","user_id")
);

-- CreateTable
CREATE TABLE "messages" (
    "id" UUID NOT NULL,
    "conversation_id" UUID NOT NULL,
    "sender_id" UUID NOT NULL,
    "client_message_id" UUID NOT NULL,
    "type" "MessageType" NOT NULL DEFAULT 'TEXT',
    "body" TEXT,
    "attachment_path" TEXT,
    "location_snapshot" JSONB,
    "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "deleted_at" TIMESTAMPTZ(6),

    CONSTRAINT "messages_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE UNIQUE INDEX "conversations_group_family_id_key" ON "conversations"("group_family_id");

-- CreateIndex
CREATE UNIQUE INDEX "conversations_family_id_direct_pair_key_key" ON "conversations"("family_id", "direct_pair_key");

-- CreateIndex
CREATE INDEX "conversation_members_user_id_idx" ON "conversation_members"("user_id");

-- CreateIndex
CREATE INDEX "messages_conversation_id_created_at_id_idx" ON "messages"("conversation_id", "created_at" DESC, "id" DESC);

-- CreateIndex
CREATE UNIQUE INDEX "messages_sender_id_client_message_id_key" ON "messages"("sender_id", "client_message_id");

-- AddForeignKey
ALTER TABLE "conversations" ADD CONSTRAINT "conversations_family_id_fkey" FOREIGN KEY ("family_id") REFERENCES "families"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "conversation_members" ADD CONSTRAINT "conversation_members_conversation_id_fkey" FOREIGN KEY ("conversation_id") REFERENCES "conversations"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "conversation_members" ADD CONSTRAINT "conversation_members_user_id_fkey" FOREIGN KEY ("user_id") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "messages" ADD CONSTRAINT "messages_conversation_id_fkey" FOREIGN KEY ("conversation_id") REFERENCES "conversations"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "messages" ADD CONSTRAINT "messages_sender_id_fkey" FOREIGN KEY ("sender_id") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- Hand-written: Prisma cannot model CHECK constraints.
-- GROUP rows carry group_family_id = family_id; DIRECT rows carry a pair key.
-- Every branch names its key IS NOT NULL: a CHECK that evaluates to NULL passes.
ALTER TABLE "conversations" ADD CONSTRAINT "conversations_type_keys_check" CHECK (
    ("type" = 'GROUP' AND "group_family_id" IS NOT NULL AND "group_family_id" = "family_id" AND "direct_pair_key" IS NULL)
    OR ("type" = 'DIRECT' AND "group_family_id" IS NULL AND "direct_pair_key" IS NOT NULL)
);

-- A TEXT message always has a body.
ALTER TABLE "messages" ADD CONSTRAINT "messages_text_body_check" CHECK ("type" <> 'TEXT' OR "body" IS NOT NULL);
