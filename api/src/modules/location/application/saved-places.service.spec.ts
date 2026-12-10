import { jest } from "@jest/globals";
import type { TransactionRunner } from "../../../shared/transaction-runner.js";
import type { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import type { NotificationPort } from "../../notifications/application/notification.port.js";
import type {
  Checkin,
  SavedPlacesRepository,
} from "./saved-places.repository.js";
import { SavedPlacesService } from "./saved-places.service.js";

it("returns the original check-in on replay without inserting or notifying twice", async () => {
  const scope = { familyId: "family", userId: "author" };
  const input = { placeId: "place", requestId: "request", type: "IN" } as const;
  const event: Checkin = {
    ...scope,
    id: "event",
    placeId: "place",
    type: "IN",
    source: "MANUAL",
    verification: "UNVERIFIED",
    createdAt: new Date(),
  };
  let saved: Checkin | null = null;
  const repo = {
    find: async () => ({ visibility: "SHARED", createdBy: "author" }),
    findCheckin: async () => saved,
    createCheckin: jest.fn(async () => (saved = event)),
  } as unknown as SavedPlacesRepository;
  const notifications = {
    notify: jest.fn<NotificationPort["notify"]>(),
    entityDeleted: jest.fn<NotificationPort["entityDeleted"]>(),
    conversationRead: jest.fn<NotificationPort["conversationRead"]>(),
  };
  const transactions: TransactionRunner = { run: (work) => work({}) };
  const membership = {
    requireActiveMembersInTransaction: async () => {},
  } as unknown as FamilyAccessPolicy;
  const service = new SavedPlacesService(
    repo,
    membership,
    transactions,
    notifications
  );

  expect(await service.checkin(scope, input)).toEqual({ event, created: true });
  expect(await service.checkin(scope, input)).toEqual({
    event,
    created: false,
  });
  expect(repo.createCheckin).toHaveBeenCalledTimes(1);
  expect(notifications.notify).toHaveBeenCalledTimes(1);
});
