DO $$
BEGIN
  IF EXISTS (
    SELECT user_id
    FROM family_members
    WHERE status = 'ACTIVE'
    GROUP BY user_id
    HAVING COUNT(*) > 1
  ) THEN
    RAISE EXCEPTION
      'Cannot enforce one active Family per Profile: duplicate ACTIVE memberships exist';
  END IF;
END $$;

CREATE UNIQUE INDEX "family_members_one_active_user_id_key"
  ON "family_members" ("user_id")
  WHERE "status" = 'ACTIVE';
