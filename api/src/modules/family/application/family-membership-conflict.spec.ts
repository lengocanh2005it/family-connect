import { isActiveFamilyMembershipUniqueError } from "./family-membership-conflict.js";

const INDEX_NAME = "family_members_one_active_user_id_key";

function p2002(meta: unknown) {
  return Object.assign(new Error("Unique constraint failed"), {
    code: "P2002",
    meta,
  });
}

describe("isActiveFamilyMembershipUniqueError", () => {
  it("recognises the index from meta.target as a column list", () => {
    expect(
      isActiveFamilyMembershipUniqueError(p2002({ target: ["user_id"] }))
    ).toBe(true);
  });

  it("recognises the index from meta.target as a constraint name", () => {
    expect(
      isActiveFamilyMembershipUniqueError(p2002({ target: INDEX_NAME }))
    ).toBe(true);
  });

  it("recognises the index from the adapter-pg driver error", () => {
    expect(
      isActiveFamilyMembershipUniqueError(
        p2002({
          driverAdapterError: { cause: { constraint: { index: INDEX_NAME } } },
        })
      )
    ).toBe(true);
  });

  it("rejects other constraints and non-P2002 errors", () => {
    expect(
      isActiveFamilyMembershipUniqueError(p2002({ target: ["email"] }))
    ).toBe(false);
    expect(
      isActiveFamilyMembershipUniqueError(
        p2002({
          driverAdapterError: {
            cause: { constraint: { index: "profiles_email_key" } },
          },
        })
      )
    ).toBe(false);
    expect(
      isActiveFamilyMembershipUniqueError(
        Object.assign(new Error("boom"), {
          code: "P2025",
          meta: { target: ["user_id"] },
        })
      )
    ).toBe(false);
    expect(isActiveFamilyMembershipUniqueError(new Error("boom"))).toBe(false);
    expect(isActiveFamilyMembershipUniqueError(null)).toBe(false);
  });
});
