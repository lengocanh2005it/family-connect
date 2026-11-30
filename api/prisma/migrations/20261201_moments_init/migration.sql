-- CreateTable
CREATE TABLE "moments" (
    "id" UUID NOT NULL,
    "family_id" UUID NOT NULL,
    "author_id" UUID NOT NULL,
    "request_id" UUID NOT NULL,
    "caption" TEXT,
    "place_label" TEXT,
    "lat" DOUBLE PRECISION,
    "lon" DOUBLE PRECISION,
    "moment_at" TIMESTAMPTZ(6) NOT NULL,
    "created_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updated_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "deleted_at" TIMESTAMPTZ(6),

    CONSTRAINT "moments_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "moment_media" (
    "moment_id" UUID NOT NULL,
    "media_id" UUID NOT NULL,
    "sort_order" INTEGER NOT NULL,

    CONSTRAINT "moment_media_pkey" PRIMARY KEY ("moment_id","sort_order")
);

-- CreateIndex
CREATE INDEX "moments_family_id_created_at_id_idx" ON "moments"("family_id", "created_at" DESC, "id" DESC);

-- CreateIndex
CREATE UNIQUE INDEX "moments_author_id_request_id_key" ON "moments"("author_id", "request_id");

-- CreateIndex
CREATE UNIQUE INDEX "moment_media_media_id_key" ON "moment_media"("media_id");

-- AddForeignKey
ALTER TABLE "moments" ADD CONSTRAINT "moments_family_id_fkey" FOREIGN KEY ("family_id") REFERENCES "families"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "moments" ADD CONSTRAINT "moments_author_id_fkey" FOREIGN KEY ("author_id") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "moment_media" ADD CONSTRAINT "moment_media_moment_id_fkey" FOREIGN KEY ("moment_id") REFERENCES "moments"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "moment_media" ADD CONSTRAINT "moment_media_media_id_fkey" FOREIGN KEY ("media_id") REFERENCES "media"("id") ON DELETE CASCADE ON UPDATE CASCADE;
