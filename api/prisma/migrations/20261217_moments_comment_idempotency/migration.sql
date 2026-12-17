-- AlterTable
ALTER TABLE "moment_comments" ADD COLUMN "client_comment_id" UUID;

-- CreateIndex
CREATE UNIQUE INDEX "moment_comments_author_id_client_comment_id_key" ON "moment_comments"("author_id", "client_comment_id");
