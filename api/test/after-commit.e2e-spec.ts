/**
 * After-commit work (realtime hints) is best-effort: the data is already
 * committed, so a failure there must never turn the request into an error.
 */
import { HintPublisher } from "../src/modules/realtime/application/hint-publisher.js";
import {
  clientHeaders,
  createFamily,
  createUser,
  loginAs,
  startTestApp,
  type TestApp,
} from "./support/index.js";

const broken = () => {
  throw new Error("realtime is down");
};

describe("After-commit callbacks", () => {
  let api: TestApp;

  beforeAll(async () => {
    api = await startTestApp({
      override: (builder) =>
        builder.overrideProvider(HintPublisher).useValue({
          publishToFamily: broken,
          publishToConversation: broken,
          publishToProfiles: broken,
        }),
    });
  });

  afterAll(async () => {
    await api?.close();
  });

  it("answers 201 to a chat message even when every hint throws", async () => {
    const alice = await createUser(api.prisma, { displayName: "Alice" });
    const bob = await createUser(api.prisma, { displayName: "Bob" });
    const family = await createFamily(api.prisma, {
      owner: alice,
      members: [bob],
    });
    const token = await loginAs(api.url, alice);
    const headers = {
      ...clientHeaders,
      Authorization: `Bearer ${token}`,
      "Content-Type": "application/json",
    };
    const group = (await (
      await fetch(`${api.url}/v1/families/${family.id}/conversations/group`, {
        headers,
      })
    ).json()) as { id: string };

    const sent = await fetch(
      `${api.url}/v1/conversations/${group.id}/messages`,
      {
        method: "POST",
        headers,
        body: JSON.stringify({
          clientMessageId: crypto.randomUUID(),
          body: "hi",
        }),
      }
    );

    expect(sent.status).toBe(201);
    expect(await api.prisma.message.count()).toBe(1);
    // The notification committed with the message, hint or not.
    expect(
      await api.prisma.notification.count({ where: { recipient_id: bob.id } })
    ).toBe(1);
  });
});
