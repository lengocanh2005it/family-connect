-- CreateTable
CREATE TABLE "moment_comments" (
    "id" UUID NOT NULL,
    "moment_id" UUID NOT NULL,
    "author_id" UUID NOT NULL,
    "request_id" UUID NOT NULL,
    "body" TEXT NOT NULL,
    "created_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "updated_at" TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    "deleted_at" TIMESTAMPTZ(6),

    CONSTRAINT "moment_comments_pkey" PRIMARY KEY ("id")
);

-- CreateIndex
CREATE INDEX "moment_comments_moment_id_created_at_id_idx" ON "moment_comments"("moment_id", "created_at", "id");

-- CreateIndex
CREATE UNIQUE INDEX "moment_comments_author_id_request_id_key" ON "moment_comments"("author_id", "request_id");

-- AddForeignKey
ALTER TABLE "moment_comments" ADD CONSTRAINT "moment_comments_moment_id_fkey" FOREIGN KEY ("moment_id") REFERENCES "moments"("id") ON DELETE CASCADE ON UPDATE CASCADE;

-- AddForeignKey
ALTER TABLE "moment_comments" ADD CONSTRAINT "moment_comments_author_id_fkey" FOREIGN KEY ("author_id") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE;
