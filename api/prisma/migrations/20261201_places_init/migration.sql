-- CreateEnum
CREATE TYPE "SavedPlaceVisibility" AS ENUM ('PRIVATE', 'SHARED');

-- CreateTable
CREATE TABLE "saved_places" (
    "id" UUID NOT NULL,
    "family_id" UUID NOT NULL,
    "created_by" UUID NOT NULL,
    "request_id" UUID NOT NULL,
    "name" TEXT NOT NULL,
    "name_key" TEXT NOT NULL,
    "lat" DOUBLE PRECISION NOT NULL,
    "lon" DOUBLE PRECISION NOT NULL,
    "visibility" "SavedPlaceVisibility" NOT NULL,
    "created_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updated_at" TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "saved_places_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE INDEX "saved_places_family_id_idx" ON "saved_places"("family_id");

-- CreateIndex
CREATE UNIQUE INDEX "saved_places_created_by_request_id_key" ON "saved_places"("created_by", "request_id");

-- CreateIndex
CREATE UNIQUE INDEX "saved_places_family_id_created_by_name_key_key" ON "saved_places"("family_id", "created_by", "name_key");

-- AddForeignKey
ALTER TABLE "saved_places" ADD CONSTRAINT "saved_places_family_id_fkey" FOREIGN KEY ("family_id") REFERENCES "families"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "saved_places" ADD CONSTRAINT "saved_places_created_by_fkey" FOREIGN KEY ("created_by") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;
