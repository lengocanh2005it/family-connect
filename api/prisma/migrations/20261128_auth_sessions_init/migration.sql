BEGIN;

-- Legacy rows have no session identity. Preserve them for explicit handling.
LOCK TABLE "refresh_tokens" IN ACCESS EXCLUSIVE MODE;
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM "refresh_tokens") THEN
        RAISE EXCEPTION 'Handle legacy refresh tokens before migrating Auth Sessions';
    END IF;
END $$;

CREATE TABLE "auth_sessions" (
    "id" UUID NOT NULL,
    "profile_id" UUID NOT NULL,
    "expires_at" TIMESTAMPTZ(6) NOT NULL,
    "ended_at" TIMESTAMPTZ(6),
    "created_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT "auth_sessions_pkey" PRIMARY KEY ("id"),
    CONSTRAINT "auth_sessions_profile_id_fkey" FOREIGN KEY ("profile_id")
        REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE
);

DROP INDEX "refresh_tokens_user_id_idx";
ALTER TABLE "refresh_tokens"
    DROP CONSTRAINT "refresh_tokens_user_id_fkey",
    DROP COLUMN "user_id",
    DROP COLUMN "expires_at",
    DROP COLUMN "revoked_at",
    ADD COLUMN "session_id" UUID NOT NULL,
    ADD COLUMN "rotated_at" TIMESTAMPTZ(6),
    ADD CONSTRAINT "refresh_tokens_session_id_fkey" FOREIGN KEY ("session_id")
        REFERENCES "auth_sessions"("id") ON DELETE CASCADE ON UPDATE CASCADE;

CREATE INDEX "auth_sessions_profile_id_idx" ON "auth_sessions"("profile_id");
CREATE INDEX "refresh_tokens_session_id_idx" ON "refresh_tokens"("session_id");

COMMIT;
