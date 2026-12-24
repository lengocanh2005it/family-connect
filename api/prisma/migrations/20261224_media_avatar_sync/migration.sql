-- A new or removed profile picture is a change of the member, like a rename
-- (docs/contracts/sync.md). The function from 20261211 stays as it is.
DROP TRIGGER "profiles_sync_touch_memberships" ON "profiles";

CREATE TRIGGER "profiles_sync_touch_memberships"
AFTER UPDATE OF "display_name", "avatar_path" ON "profiles"
FOR EACH ROW WHEN (
  OLD."display_name" IS DISTINCT FROM NEW."display_name"
  OR OLD."avatar_path" IS DISTINCT FROM NEW."avatar_path"
)
EXECUTE FUNCTION "sync_touch_profile_memberships"();
