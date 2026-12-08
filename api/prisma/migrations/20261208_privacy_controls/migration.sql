CREATE TYPE "DataDeletionRequestState" AS ENUM ('PENDING', 'RESOLVED');

CREATE TABLE "stop_all_sharing_commands" (
  "profile_id" UUID NOT NULL REFERENCES "profiles"("id") ON DELETE CASCADE,
  "command_id" UUID NOT NULL,
  "executed_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY ("profile_id", "command_id")
);

CREATE TABLE "data_deletion_requests" (
  "profile_id" UUID NOT NULL REFERENCES "profiles"("id") ON DELETE CASCADE,
  "request_id" UUID NOT NULL,
  "state" "DataDeletionRequestState" NOT NULL DEFAULT 'PENDING',
  "created_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
  "resolved_at" TIMESTAMPTZ(6),
  PRIMARY KEY ("profile_id", "request_id"),
  CHECK (("state" = 'PENDING' AND "resolved_at" IS NULL) OR
         ("state" = 'RESOLVED' AND "resolved_at" IS NOT NULL))
);

CREATE UNIQUE INDEX "data_deletion_requests_one_pending_profile_key"
  ON "data_deletion_requests" ("profile_id") WHERE "state" = 'PENDING';

CREATE TABLE "data_deletion_request_keys" (
  "profile_id" UUID NOT NULL,
  "request_id" UUID NOT NULL,
  "canonical_request_id" UUID NOT NULL,
  PRIMARY KEY ("profile_id", "request_id"),
  FOREIGN KEY ("profile_id", "canonical_request_id")
    REFERENCES "data_deletion_requests"("profile_id", "request_id") ON DELETE CASCADE
);
