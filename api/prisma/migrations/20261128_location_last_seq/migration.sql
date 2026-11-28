BEGIN;

ALTER TABLE "location_shares" ADD COLUMN "last_seq" INTEGER NOT NULL DEFAULT -1;

UPDATE "location_shares" AS share
SET "last_seq" = latest."seq"
FROM (
  SELECT "share_id", MAX("seq") AS "seq"
  FROM "location_samples"
  GROUP BY "share_id"
) AS latest
WHERE share."id" = latest."share_id";

COMMIT;
