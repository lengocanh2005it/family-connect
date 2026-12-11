-- Help message (F20, #256): a request for help a member writes to the family.
-- It reuses messages.body and messages.location_snapshot, so only the enum grows.
-- Expand-only: servers that do not know HELP keep working, since they never write it.

-- AlterEnum
ALTER TYPE "MessageType" ADD VALUE 'HELP';
