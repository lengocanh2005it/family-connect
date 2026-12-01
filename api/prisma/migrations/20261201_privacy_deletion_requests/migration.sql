-- CreateEnum
CREATE TYPE "DataDeletionRequestStatus" AS ENUM ('PENDING', 'DONE');

-- CreateTable
CREATE TABLE "data_deletion_requests" (
    "id" UUID NOT NULL,
    "profile_id" UUID NOT NULL,
    "reason" TEXT,
    "status" "DataDeletionRequestStatus" NOT NULL DEFAULT 'PENDING',
    "created_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "data_deletion_requests_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE INDEX "data_deletion_requests_profile_id_idx" ON "data_deletion_requests"("profile_id");

-- AddForeignKey
ALTER TABLE "data_deletion_requests" ADD CONSTRAINT "data_deletion_requests_profile_id_fkey" FOREIGN KEY ("profile_id") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- One open request per profile: a second tap returns the stored one (W3-N1).
CREATE UNIQUE INDEX "data_deletion_requests_one_pending_per_profile" ON "data_deletion_requests"("profile_id") WHERE "status" = 'PENDING';
