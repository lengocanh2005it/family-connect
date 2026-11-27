-- AlterTable: add last_seq to location_shares for monotonic seq guard (W1-T7)
ALTER TABLE "location_shares" ADD COLUMN "last_seq" INTEGER NOT NULL DEFAULT 0;
