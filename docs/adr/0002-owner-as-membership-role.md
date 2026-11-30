---
status: accepted
---

# Family owner is a membership role

A Family Owner is the family member whose `family_members.role` is `OWNER`. The `families` table has no `owner_user_id` column, which deviates from `docs/srs/07-database-design.md`.

A second owner column would duplicate the role and could drift out of sync with it, so one source of truth is safer. Each family must have exactly one `OWNER` membership; use cases (create family, transfer ownership, leave, dissolve) enforce that invariant inside a transaction. If a database-level guarantee is needed later, add a partial unique index on `family_members(family_id) WHERE role = 'OWNER'`.
