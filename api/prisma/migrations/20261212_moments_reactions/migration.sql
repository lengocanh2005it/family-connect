-- Moment reactions (F14, W3-H6): one reaction per member per moment.

-- CreateEnum
CREATE TYPE "ReactionType" AS ENUM ('LIKE', 'LOVE', 'HAHA', 'WOW', 'SAD');

-- CreateTable
CREATE TABLE "moment_reactions" (
    "moment_id" UUID NOT NULL,
    "user_id" UUID NOT NULL,
    "type" "ReactionType" NOT NULL,
    "created_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updated_at" TIMESTAMPTZ(6) NOT NULL,

    CONSTRAINT "moment_reactions_pkey" PRIMARY KEY ("moment_id","user_id")
);

-- CreateIndex
CREATE INDEX "moment_reactions_user_id_idx" ON "moment_reactions"("user_id");

-- AddForeignKey
ALTER TABLE "moment_reactions" ADD CONSTRAINT "moment_reactions_moment_id_fkey" FOREIGN KEY ("moment_id") REFERENCES "moments"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "moment_reactions" ADD CONSTRAINT "moment_reactions_user_id_fkey" FOREIGN KEY ("user_id") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;


-- The moment DTO shows the reaction counts, so adding, changing or removing a
-- reaction is a change of the moment for the sync stream (docs/contracts/sync.md),
-- like a comment. "moments_sync_touch" stamps updated_at from the database clock.
CREATE FUNCTION "sync_touch_reaction_moment"() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'DELETE' THEN
    UPDATE "moments" SET "updated_at" = "updated_at" WHERE "id" = OLD."moment_id";
  ELSE
    UPDATE "moments" SET "updated_at" = "updated_at" WHERE "id" = NEW."moment_id";
  END IF;
  RETURN NULL;
END $$;

CREATE TRIGGER "moment_reactions_sync_touch_moment_insert_delete"
AFTER INSERT OR DELETE ON "moment_reactions"
FOR EACH ROW EXECUTE FUNCTION "sync_touch_reaction_moment"();

CREATE TRIGGER "moment_reactions_sync_touch_moment_update"
AFTER UPDATE OF "type" ON "moment_reactions"
FOR EACH ROW WHEN (OLD."type" IS DISTINCT FROM NEW."type")
EXECUTE FUNCTION "sync_touch_reaction_moment"();
