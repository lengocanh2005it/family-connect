-- CreateEnum
CREATE TYPE "PlaceVisibility" AS ENUM ('PRIVATE', 'SHARED');

-- CreateEnum
CREATE TYPE "CheckinType" AS ENUM ('IN', 'OUT');

-- CreateEnum
CREATE TYPE "CheckinSource" AS ENUM ('MANUAL');

-- CreateEnum
CREATE TYPE "CheckinVerification" AS ENUM ('VERIFIED', 'UNVERIFIED');

-- CreateTable
CREATE TABLE "saved_places" (
    "id" UUID NOT NULL,
    "family_id" UUID NOT NULL,
    "created_by" UUID NOT NULL,
    "name" TEXT NOT NULL,
    "description" TEXT,
    "lat" DOUBLE PRECISION NOT NULL,
    "lon" DOUBLE PRECISION NOT NULL,
    "radius" INTEGER NOT NULL,
    "visibility" "PlaceVisibility" NOT NULL,
    "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "deleted_at" TIMESTAMPTZ(3),

    CONSTRAINT "saved_places_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "checkins" (
    "id" UUID NOT NULL,
    "family_id" UUID NOT NULL,
    "user_id" UUID NOT NULL,
    "place_id" UUID NOT NULL,
    "request_id" UUID NOT NULL,
    "type" "CheckinType" NOT NULL,
    "source" "CheckinSource" NOT NULL,
    "verification" "CheckinVerification" NOT NULL,
    "private" BOOLEAN NOT NULL,
    "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "checkins_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE UNIQUE INDEX "saved_places_family_id_id_key" ON "saved_places"("family_id", "id");

-- CreateIndex
CREATE INDEX "checkins_family_id_created_at_id_idx" ON "checkins"("family_id", "created_at", "id");

-- CreateIndex
CREATE INDEX "checkins_family_id_place_id_idx" ON "checkins"("family_id", "place_id");

-- CreateIndex
CREATE UNIQUE INDEX "checkins_family_id_user_id_request_id_key" ON "checkins"("family_id", "user_id", "request_id");

-- AddForeignKey
ALTER TABLE "saved_places" ADD CONSTRAINT "saved_places_family_id_fkey" FOREIGN KEY ("family_id") REFERENCES "families"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "saved_places" ADD CONSTRAINT "saved_places_created_by_fkey" FOREIGN KEY ("created_by") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "checkins" ADD CONSTRAINT "checkins_family_id_fkey" FOREIGN KEY ("family_id") REFERENCES "families"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "checkins" ADD CONSTRAINT "checkins_user_id_fkey" FOREIGN KEY ("user_id") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "checkins" ADD CONSTRAINT "checkins_family_id_place_id_fkey" FOREIGN KEY ("family_id", "place_id") REFERENCES "saved_places"("family_id", "id") ON DELETE CASCADE ON UPDATE CASCADE;
