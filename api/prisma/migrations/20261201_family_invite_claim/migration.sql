BEGIN;

ALTER TABLE "family_invites" DROP CONSTRAINT "family_invites_created_by_fkey";

ALTER TABLE "family_invites"
  ALTER COLUMN "created_by" DROP NOT NULL,
  ADD COLUMN "claimed_by" UUID;

ALTER TABLE "family_invites"
  ADD CONSTRAINT "family_invites_created_by_fkey" FOREIGN KEY ("created_by") REFERENCES "profiles"("id") ON DELETE SET NULL ON UPDATE CASCADE,
  ADD CONSTRAINT "family_invites_claimed_by_fkey" FOREIGN KEY ("claimed_by") REFERENCES "profiles"("id") ON DELETE SET NULL ON UPDATE CASCADE;

COMMIT;
