import { jest } from "@jest/globals";
import type { TransactionRunner } from "../../../shared/transaction-runner.js";
import type { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import type {
  NotificationPort,
  NotifiedRecipient,
} from "../../notifications/application/notification.port.js";
import type { HintPublisher } from "../../realtime/application/hint-publisher.js";
import type {
  Checkin,
  SavedPlacesRepository,
} from "./saved-places.repository.js";
import { SavedPlacesService } from "./saved-places.service.js";

const notificationId = "33333333-3333-4333-8333-333333333333";
const recipientId = "44444444-4444-4444-8444-444444444444";

function fakeHints() {
  return {
    publishToFamily: jest.fn<HintPublisher["publishToFamily"]>(),
    publishToConversation: jest.fn<HintPublisher["publishToConversation"]>(),
    publishToProfiles: jest.fn<HintPublisher["publishToProfiles"]>(),
  };
}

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
    findCheckin: async () =>
      saved && { event: saved, originalPlaceId: input.placeId },
    createCheckin: jest.fn(async () => (saved = event)),
  } as unknown as SavedPlacesRepository;
  const notifications = {
    notify: jest.fn<NotificationPort["notify"]>(async () => []),
    entityDeleted: jest.fn<NotificationPort["entityDeleted"]>(),
    conversationRead: jest.fn<NotificationPort["conversationRead"]>(),
  };
  const transactions: TransactionRunner = { run: (work) => work({}) };
  const membership = {
    requireActiveMembersInTransaction: async () => {},
  } as unknown as FamilyAccessPolicy;
  const hints = fakeHints();
  const service = new SavedPlacesService(
    repo,
    membership,
    transactions,
    notifications,
    hints
  );

  expect(await service.checkin(scope, input)).toEqual({ event, created: true });
  expect(await service.checkin(scope, input)).toEqual({
    event,
    created: false,
  });
  expect(repo.createCheckin).toHaveBeenCalledTimes(1);
  expect(notifications.notify).toHaveBeenCalledTimes(1);
  expect(hints.publishToProfiles).not.toHaveBeenCalled();
});

it.each([
  ["SHARED", 1],
  ["PRIVATE", 0],
] as const)(
  "a %s place check-in publishes one hint per notified recipient (%i)",
  async (visibility, expectedHints) => {
    const scope = { familyId: "family", userId: "author" };
    const input = {
      placeId: "place",
      requestId: "request",
      type: "IN",
    } as const;
    const event: Checkin = {
      ...scope,
      id: "event",
      placeId: "place",
      type: "IN",
      source: "MANUAL",
      verification: "UNVERIFIED",
      createdAt: new Date(),
    };
    const repo = {
      find: async () => ({ visibility, createdBy: "author" }),
      findCheckin: async () => null,
      createCheckin: jest.fn(async () => event),
    } as unknown as SavedPlacesRepository;
    const notified: NotifiedRecipient[] = [{ recipientId, notificationId }];
    const notifications = {
      notify: jest.fn<NotificationPort["notify"]>(async () => notified),
      entityDeleted: jest.fn<NotificationPort["entityDeleted"]>(),
      conversationRead: jest.fn<NotificationPort["conversationRead"]>(),
    };
    const transactions: TransactionRunner = { run: (work) => work({}) };
    const membership = {
      requireActiveMembersInTransaction: async () => {},
    } as unknown as FamilyAccessPolicy;
    const hints = fakeHints();
    const service = new SavedPlacesService(
      repo,
      membership,
      transactions,
      notifications,
      hints
    );

    await service.checkin(scope, input);

    expect(hints.publishToProfiles).toHaveBeenCalledTimes(expectedHints);
    if (expectedHints) {
      expect(hints.publishToProfiles).toHaveBeenCalledWith([recipientId], {
        type: "notification.created",
        notificationId,
        occurredAt: event.createdAt,
      });
    }
  }
);
