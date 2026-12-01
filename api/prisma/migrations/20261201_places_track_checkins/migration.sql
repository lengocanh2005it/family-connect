-- CreateEnum
CREATE TYPE "CheckinType" AS ENUM ('IN', 'OUT');

-- CreateEnum
CREATE TYPE "CheckinSource" AS ENUM ('MANUAL');

-- CreateEnum
CREATE TYPE "CheckinVerification" AS ENUM ('VERIFIED', 'UNVERIFIED');

-- CreateTable
CREATE TABLE "checkins" (
    "id" UUID NOT NULL,
    "family_id" UUID NOT NULL,
    "user_id" UUID NOT NULL,
    "place_id" UUID NOT NULL,
    "request_id" UUID NOT NULL,
    "type" "CheckinType" NOT NULL,
    "source" "CheckinSource" NOT NULL DEFAULT 'MANUAL',
    "verification" "CheckinVerification" NOT NULL,
    "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "checkins_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE INDEX "checkins_family_id_created_at_id_idx" ON "checkins"("family_id", "created_at" DESC, "id" DESC);

-- CreateIndex
CREATE INDEX "checkins_place_id_idx" ON "checkins"("place_id");

-- CreateIndex
CREATE UNIQUE INDEX "checkins_user_id_request_id_key" ON "checkins"("user_id", "request_id");

-- AddForeignKey
ALTER TABLE "checkins" ADD CONSTRAINT "checkins_family_id_fkey" FOREIGN KEY ("family_id") REFERENCES "families"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "checkins" ADD CONSTRAINT "checkins_user_id_fkey" FOREIGN KEY ("user_id") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "checkins" ADD CONSTRAINT "checkins_place_id_fkey" FOREIGN KEY ("place_id") REFERENCES "saved_places"("id") ON DELETE CASCADE ON UPDATE CASCADE;
