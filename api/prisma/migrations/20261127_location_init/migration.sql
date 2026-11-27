-- CreateEnum
CREATE TYPE "LocationShareState" AS ENUM ('ACTIVE', 'STOPPED', 'EXPIRED');

-- CreateEnum
CREATE TYPE "LocationVisibilityMode" AS ENUM ('FAMILY', 'RECIPIENTS');

-- CreateTable
CREATE TABLE "location_shares" (
    "id" UUID NOT NULL,
    "family_id" UUID NOT NULL,
    "owner_user_id" UUID NOT NULL,
    "state" "LocationShareState" NOT NULL DEFAULT 'ACTIVE',
    "visibility_mode" "LocationVisibilityMode" NOT NULL DEFAULT 'FAMILY',
    "command_id" TEXT NOT NULL,
    "started_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "expires_at" TIMESTAMPTZ(6) NOT NULL,
    "revoked_at" TIMESTAMPTZ(6),

    CONSTRAINT "location_shares_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "location_share_recipients" (
    "share_id" UUID NOT NULL,
    "recipient_user_id" UUID NOT NULL,

    CONSTRAINT "location_share_recipients_pkey" PRIMARY KEY ("share_id","recipient_user_id")
);

-- CreateTable
CREATE TABLE "location_samples" (
    "id" UUID NOT NULL,
    "share_id" UUID NOT NULL,
    "client_sample_id" TEXT NOT NULL,
    "seq" INTEGER NOT NULL,
    "lat" DOUBLE PRECISION NOT NULL,
    "lon" DOUBLE PRECISION NOT NULL,
    "accuracy_m" DOUBLE PRECISION NOT NULL,
    "captured_at" TIMESTAMPTZ(6) NOT NULL,
    "received_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "battery_pct" INTEGER,

    CONSTRAINT "location_samples_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE UNIQUE INDEX "location_shares_command_id_key" ON "location_shares"("command_id");

-- CreateIndex
CREATE INDEX "location_shares_owner_user_id_idx" ON "location_shares"("owner_user_id");

-- CreateIndex
CREATE INDEX "location_shares_family_id_idx" ON "location_shares"("family_id");

-- CreateIndex
CREATE INDEX "location_samples_share_id_seq_idx" ON "location_samples"("share_id", "seq");

-- CreateIndex
CREATE UNIQUE INDEX "location_samples_share_id_client_sample_id_key" ON "location_samples"("share_id", "client_sample_id");

-- AddForeignKey
ALTER TABLE "location_shares" ADD CONSTRAINT "location_shares_family_id_fkey" FOREIGN KEY ("family_id") REFERENCES "families"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "location_shares" ADD CONSTRAINT "location_shares_owner_user_id_fkey" FOREIGN KEY ("owner_user_id") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "location_share_recipients" ADD CONSTRAINT "location_share_recipients_share_id_fkey" FOREIGN KEY ("share_id") REFERENCES "location_shares"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "location_share_recipients" ADD CONSTRAINT "location_share_recipients_recipient_user_id_fkey" FOREIGN KEY ("recipient_user_id") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "location_samples" ADD CONSTRAINT "location_samples_share_id_fkey" FOREIGN KEY ("share_id") REFERENCES "location_shares"("id") ON DELETE CASCADE ON UPDATE CASCADE;
