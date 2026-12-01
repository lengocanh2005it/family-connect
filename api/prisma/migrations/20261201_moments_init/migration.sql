-- CreateTable
CREATE TABLE "media_objects" (
    "id" UUID NOT NULL,
    "family_id" UUID NOT NULL,
    "uploader_id" UUID NOT NULL,
    "storage_path" TEXT NOT NULL,
    "mime_type" TEXT NOT NULL,
    "size_bytes" INTEGER NOT NULL,
    "created_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT "media_objects_pkey" PRIMARY KEY ("id")
);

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
    "moment_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "created_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updated_at" TIMESTAMPTZ(6) NOT NULL,
    "deleted_at" TIMESTAMPTZ(6),

    CONSTRAINT "moments_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "moment_media" (
    "id" UUID NOT NULL,
    "moment_id" UUID NOT NULL,
    "media_id" UUID NOT NULL,
    "sort_order" INTEGER NOT NULL DEFAULT 0,

    CONSTRAINT "moment_media_pkey" PRIMARY KEY ("id")
);

-- CreateTable
CREATE TABLE "moment_comments" (
    "id" UUID NOT NULL,
    "moment_id" UUID NOT NULL,
    "author_id" UUID NOT NULL,
    "body" TEXT NOT NULL,
    "created_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updated_at" TIMESTAMPTZ(6) NOT NULL,
    "deleted_at" TIMESTAMPTZ(6),

    CONSTRAINT "moment_comments_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE INDEX "media_objects_family_id_idx" ON "media_objects"("family_id");

-- CreateIndex
CREATE INDEX "media_objects_uploader_id_idx" ON "media_objects"("uploader_id");

-- CreateIndex
CREATE INDEX "media_objects_created_at_idx" ON "media_objects"("created_at");

-- CreateIndex
CREATE INDEX "moments_family_id_deleted_at_created_at_idx" ON "moments"("family_id", "deleted_at", "created_at");

-- CreateIndex
CREATE INDEX "moments_author_id_idx" ON "moments"("author_id");

-- CreateIndex
CREATE UNIQUE INDEX "moments_author_id_request_id_key" ON "moments"("author_id", "request_id");

-- CreateIndex
CREATE INDEX "moment_media_moment_id_sort_order_idx" ON "moment_media"("moment_id", "sort_order");

-- CreateIndex
CREATE INDEX "moment_media_media_id_idx" ON "moment_media"("media_id");

-- CreateIndex
CREATE UNIQUE INDEX "moment_media_moment_id_media_id_key" ON "moment_media"("moment_id", "media_id");

-- CreateIndex
CREATE INDEX "moment_comments_moment_id_deleted_at_created_at_idx" ON "moment_comments"("moment_id", "deleted_at", "created_at");

-- CreateIndex
CREATE INDEX "moment_comments_author_id_idx" ON "moment_comments"("author_id");

-- AddForeignKey
ALTER TABLE "media_objects" ADD CONSTRAINT "media_objects_family_id_fkey" FOREIGN KEY ("family_id") REFERENCES "families"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "media_objects" ADD CONSTRAINT "media_objects_uploader_id_fkey" FOREIGN KEY ("uploader_id") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "moments" ADD CONSTRAINT "moments_family_id_fkey" FOREIGN KEY ("family_id") REFERENCES "families"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "moments" ADD CONSTRAINT "moments_author_id_fkey" FOREIGN KEY ("author_id") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "moment_media" ADD CONSTRAINT "moment_media_moment_id_fkey" FOREIGN KEY ("moment_id") REFERENCES "moments"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "moment_media" ADD CONSTRAINT "moment_media_media_id_fkey" FOREIGN KEY ("media_id") REFERENCES "media_objects"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "moment_comments" ADD CONSTRAINT "moment_comments_moment_id_fkey" FOREIGN KEY ("moment_id") REFERENCES "moments"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "moment_comments" ADD CONSTRAINT "moment_comments_author_id_fkey" FOREIGN KEY ("author_id") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;
