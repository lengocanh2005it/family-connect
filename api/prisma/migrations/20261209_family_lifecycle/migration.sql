CREATE TYPE "FamilyLifecycleAction" AS ENUM ('LEAVE', 'DISSOLVE', 'REMOVE');

CREATE TABLE "family_lifecycle_commands" (
    "profile_id" UUID NOT NULL,
    "request_id" UUID NOT NULL,
    "action" "FamilyLifecycleAction" NOT NULL,
    "family_id" UUID,
    "target_family_id" UUID NOT NULL,
    "transfer_to_user_id" UUID,
    PRIMARY KEY ("profile_id", "request_id"),
    FOREIGN KEY ("profile_id") REFERENCES "profiles"("id") ON DELETE CASCADE,
    FOREIGN KEY ("family_id") REFERENCES "families"("id") ON DELETE SET NULL
);

CREATE INDEX "family_lifecycle_commands_family_id_idx" ON "family_lifecycle_commands"("family_id");

CREATE TYPE "FamilyCleanupKind" AS ENUM ('MEDIA_DELETE', 'REALTIME_EVICT');

CREATE TABLE "family_cleanup_tasks" (
    "id" UUID NOT NULL DEFAULT gen_random_uuid(),
    "dedup_key" TEXT NOT NULL,
    "kind" "FamilyCleanupKind" NOT NULL,
    "family_id" UUID NOT NULL,
    "user_id" UUID,
    "storage_path" TEXT,
    "attempts" INTEGER NOT NULL DEFAULT 0,
    "next_attempt_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "last_error" TEXT,
    "completed_at" TIMESTAMPTZ(6),
    "created_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY ("id")
);

CREATE UNIQUE INDEX "family_cleanup_tasks_dedup_key_key" ON "family_cleanup_tasks"("dedup_key");

CREATE INDEX "family_cleanup_tasks_completed_at_next_attempt_at_idx"
  ON "family_cleanup_tasks"("completed_at", "next_attempt_at");
