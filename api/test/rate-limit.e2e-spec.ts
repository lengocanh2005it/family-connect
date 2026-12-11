import {
  FastifyAdapter,
  NestFastifyApplication,
} from "@nestjs/platform-fastify";
import { Test } from "@nestjs/testing";
import { configureApp } from "../src/configure-app.js";
import { AccessTokenVerifier } from "../src/modules/auth/application/access-token.js";
import {
  LoginUseCase,
  LogoutUseCase,
  RefreshUseCase,
  RegisterUseCase,
} from "../src/modules/auth/application/auth.use-cases.js";
import { AuthController } from "../src/modules/auth/presentation/auth.controller.js";
import { ClaimFamilyInviteUseCase } from "../src/modules/family/application/claim-family-invite.use-case.js";
import { CreateFamilyInviteUseCase } from "../src/modules/family/application/create-family-invite.use-case.js";
import {
  DissolveFamilyUseCase,
  LeaveFamilyUseCase,
  RemoveFamilyMemberUseCase,
} from "../src/modules/family/application/family-lifecycle.use-cases.js";
import {
  CreateFamilyUseCase,
  ListFamilyMembersUseCase,
  ListMyFamiliesUseCase,
} from "../src/modules/family/application/family-management.use-cases.js";
import { GetFamilyUseCase } from "../src/modules/family/application/get-family.use-case.js";
import {
  ListFamilyInvitesUseCase,
  RevokeFamilyInviteUseCase,
} from "../src/modules/family/application/list-revoke-family-invites.use-case.js";
import { PreviewFamilyInviteUseCase } from "../src/modules/family/application/preview-family-invite.use-case.js";
import {
  ClearMemberStatusUseCase,
  SetMemberStatusUseCase,
} from "../src/modules/family/application/member-status.use-cases.js";
import { FamilyController } from "../src/modules/family/presentation/family.controller.js";
import { InvitesController } from "../src/modules/family/presentation/invites.controller.js";
import { parseTrustProxy } from "../src/shared/client-ip.js";
import { RateLimiter } from "../src/shared/rate-limiter.js";
import { SharedModule } from "../src/shared/shared.module.js";

const throttleBody = {
  code: "TOO_MANY_REQUESTS",
  message: "Too many requests",
};
const ip = "192.0.2.1";
const otherIp = "192.0.2.2";

async function startApp(
  limits: NodeJS.ProcessEnv,
  trustedProxies = "127.0.0.1"
): Promise<NestFastifyApplication> {
  const module = await Test.createTestingModule({
    imports: [SharedModule],
    controllers: [AuthController, InvitesController, FamilyController],
    providers: [
      {
        provide: RegisterUseCase,
        useValue: { execute: () => ({ id: "test" }) },
      },
      {
        provide: CreateFamilyInviteUseCase,
        useValue: {
          execute: () => ({
            token: "test-token",
            expiresAt: new Date(Date.now() + 900_000),
          }),
        },
      },
      ...[
        GetFamilyUseCase,
        CreateFamilyUseCase,
        ListMyFamiliesUseCase,
        ListFamilyMembersUseCase,
        LeaveFamilyUseCase,
        DissolveFamilyUseCase,
        RemoveFamilyMemberUseCase,
      ].map((provide) => ({ provide, useValue: {} })),
      ...[
        LoginUseCase,
        LogoutUseCase,
        RefreshUseCase,
        ClaimFamilyInviteUseCase,
        PreviewFamilyInviteUseCase,
        ListFamilyInvitesUseCase,
        RevokeFamilyInviteUseCase,
        SetMemberStatusUseCase,
        ClearMemberStatusUseCase,
      ].map((provide) => ({ provide, useValue: {} })),
      {
        provide: AccessTokenVerifier,
        useValue: {
          authenticate: (authorization?: string) => {
            const userId = authorization?.match(/^Bearer (alice|bob)$/)?.[1];
            return userId && { userId };
          },
        },
      },
    ],
  })
    .overrideProvider(RateLimiter)
    .useValue(new RateLimiter(limits))
    .compile();

  const app = module.createNestApplication<NestFastifyApplication>(
    new FastifyAdapter({ trustProxy: parseTrustProxy(trustedProxies) })
  );
  configureApp(app);
  await app.listen(0, "127.0.0.1");
  return app;
}

describe("HTTP rate limits", () => {
  let app: NestFastifyApplication | undefined;

  afterEach(async () => {
    await app?.close();
    app = undefined;
  });

  async function post(
    path: string,
    payload: object = {},
    forwardedFor = ip,
    headers: Record<string, string> = {}
  ): Promise<Response> {
    return fetch(`${await app!.getUrl()}/v1/${path}`, {
      method: "POST",
      body: JSON.stringify(payload),
      headers: {
        "content-type": "application/json",
        "x-client-platform": "android",
        "x-client-version": "99.0.0",
        ...(forwardedFor ? { "x-forwarded-for": forwardedFor } : {}),
        ...headers,
      },
    });
  }

  it.each([
    ["auth/login", "RATE_LIMIT_LOGIN_IP", 400],
    ["auth/register", "RATE_LIMIT_REGISTER_IP", 400],
    ["invites/claim", "RATE_LIMIT_INVITE_CLAIM_IP", 401],
    ["invites/preview", "RATE_LIMIT_INVITE_PREVIEW_IP", 401],
  ])(
    "blocks requests beyond the IP quota on %s",
    async (path, policy, allowedStatus) => {
      app = await startApp({ [policy]: "1/60" });
      const responses = await Promise.all([post(path), post(path), post(path)]);
      expect(responses.map((reply) => reply.status).sort()).toEqual([
        allowedStatus,
        429,
        429,
      ]);
      for (const response of responses.filter(
        (reply) => reply.status === 429
      )) {
        expect(await response.json()).toEqual(throttleBody);
        expect(response.headers.get("retry-after")).toBe("60");
      }
      expect((await post(path, {}, otherIp)).status).toBe(allowedStatus);
    }
  );

  it("counts successful registrations against the same IP quota", async () => {
    app = await startApp({ RATE_LIMIT_REGISTER_IP: "1/60" });
    const profile = {
      email: "test@example.test",
      displayName: "Test User",
      password: "test-only-password",
    };
    expect((await post("auth/register", profile)).status).toBe(201);
    expect((await post("auth/register", profile)).status).toBe(429);
  });

  it("normalizes login emails and returns the longest blocking wait", async () => {
    app = await startApp({
      RATE_LIMIT_LOGIN_IP: "1/30",
      RATE_LIMIT_LOGIN_EMAIL: "1/90",
    });
    const login = (email: string, address: string) =>
      post("auth/login", { email }, address);
    expect((await login("  USER@EXAMPLE.TEST  ", ip)).status).toBe(400);
    expect(
      (await login("user@example.test", otherIp)).headers.get("retry-after")
    ).toBe("90");
    expect(
      (await login("other@example.test", otherIp)).headers.get("retry-after")
    ).toBe("30");
    const blocked = await login("other@example.test", otherIp);
    expect(blocked.status).toBe(429);
    expect(blocked.headers.get("retry-after")).toBe("90");
  });

  it("runs the invite IP check before JWT and the Profile check after JWT", async () => {
    app = await startApp({
      RATE_LIMIT_INVITE_CLAIM_IP: "1/30",
      RATE_LIMIT_INVITE_CLAIM_PROFILE: "1/90",
    });
    const claim = (profile: string, address: string) =>
      post("invites/claim", {}, address, {
        authorization: `Bearer ${profile}`,
      });
    expect((await claim("invalid", ip)).status).toBe(401);
    expect((await claim("alice", ip)).headers.get("retry-after")).toBe("30");
    expect((await claim("alice", otherIp)).status).toBe(400);
    expect((await claim("alice", "192.0.2.3")).headers.get("retry-after")).toBe(
      "90"
    );
    expect((await claim("bob", "192.0.2.4")).status).toBe(400);
  });

  it("limits Family Invite creation per Profile after JWT, honoring the env override", async () => {
    app = await startApp({ RATE_LIMIT_INVITE_CREATE_PROFILE: "2/900" });
    const create = (profile?: string) =>
      post(`families/${crypto.randomUUID()}/invites`, {}, ip, {
        ...(profile ? { authorization: `Bearer ${profile}` } : {}),
      });
    expect((await create("alice")).status).toBe(201);
    expect((await create("alice")).status).toBe(201);
    const blocked = await create("alice");
    expect(blocked.status).toBe(429);
    expect(await blocked.json()).toEqual(throttleBody);
    expect(blocked.headers.get("retry-after")).toBe("900");
    // JWT runs before the Profile limiter: unauthenticated is 401, not 429.
    expect((await create()).status).toBe(401);
    // The bucket is per Profile, so another Owner is unaffected.
    expect((await create("bob")).status).toBe(201);
  });

  it("runs the invite preview IP check before JWT and the Profile check after JWT", async () => {
    app = await startApp({
      RATE_LIMIT_INVITE_PREVIEW_IP: "1/30",
      RATE_LIMIT_INVITE_PREVIEW_PROFILE: "1/90",
    });
    const preview = (profile: string, address: string) =>
      post("invites/preview", {}, address, {
        authorization: `Bearer ${profile}`,
      });
    expect((await preview("invalid", ip)).status).toBe(401);
    expect((await preview("alice", ip)).headers.get("retry-after")).toBe("30");
    expect((await preview("alice", otherIp)).status).toBe(400);
    expect(
      (await preview("alice", "192.0.2.3")).headers.get("retry-after")
    ).toBe("90");
    expect((await preview("bob", "192.0.2.4")).status).toBe(400);
  });

  it.each(["", "10.20.0.0/24"])(
    "ignores forwarding from an untrusted peer (%j)",
    async (allowlist) => {
      app = await startApp({ RATE_LIMIT_LOGIN_IP: "1/60" }, allowlist);
      expect((await post("auth/login", {}, ip)).status).toBe(400);
      expect((await post("auth/login", {}, otherIp)).status).toBe(429);
    }
  );

  it("uses forwarded client IPs only from a trusted proxy", async () => {
    app = await startApp({ RATE_LIMIT_LOGIN_IP: "1/60" }, "127.0.0.1");
    expect((await post("auth/login", {}, ip)).status).toBe(400);
    expect((await post("auth/login", {}, otherIp)).status).toBe(400);
  });

  it("groups IPv6 addresses by /64 and canonicalizes mapped IPv4", async () => {
    app = await startApp(
      { RATE_LIMIT_LOGIN_IP: "1/60" },
      "127.0.0.1,10.20.0.0/24"
    );
    expect((await post("auth/login", {}, "2001:db8:0:55::1")).status).toBe(400);
    expect(
      (await post("auth/login", {}, "2001:0DB8::55:0:0:0:99, 10.20.0.2")).status
    ).toBe(429);
    expect((await post("auth/login", {}, "2001:db8:0:56::1")).status).toBe(400);
    expect((await post("auth/login", {}, ip)).status).toBe(400);
    expect((await post("auth/login", {}, `::ffff:${ip}`)).status).toBe(429);
    expect((await post("auth/login", {}, `192.0.2.99, ${ip}`)).status).toBe(
      429
    );
  });
});
