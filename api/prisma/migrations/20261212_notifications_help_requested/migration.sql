-- Help message notification (F20, #256): a help message in the family chat gets
-- an inbox row of its own instead of joining the collapsed GROUP_MESSAGES row.
-- It reuses the MESSAGE entity type, so only the event enum grows.
-- Expand-only: servers that do not know HELP_REQUESTED never write it.

-- AlterEnum
ALTER TYPE "NotificationEventType" ADD VALUE 'HELP_REQUESTED';
