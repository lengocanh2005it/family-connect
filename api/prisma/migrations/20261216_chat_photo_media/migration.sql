-- AlterTable
ALTER TABLE "messages" DROP COLUMN "attachment_path",
ADD COLUMN     "media_id" UUID;

-- CreateIndex
CREATE INDEX "messages_media_id_idx" ON "messages"("media_id");

-- AddForeignKey
ALTER TABLE "messages" ADD CONSTRAINT "messages_media_id_fkey" FOREIGN KEY ("media_id") REFERENCES "media_objects"("id") ON DELETE RESTRICT ON UPDATE CASCADE;
