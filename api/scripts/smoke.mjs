#!/usr/bin/env node
// Post-deploy smoke check: /health, register and login.
// Run inside the API container: docker compose ... exec -T api node scripts/smoke.mjs [base-url]
// A high client version keeps the check independent of MIN_SUPPORTED_APP_VERSION.
const baseUrl = (
  process.argv[2] ??
  process.env.SMOKE_BASE_URL ??
  "http://localhost:3000"
).replace(/\/$/, "");
const headers = {
  "content-type": "application/json",
  "x-client-platform": "android",
  "x-client-version": "999.0.0",
};

async function request(name, path, init, expected) {
  const response = await fetch(`${baseUrl}${path}`, {
    ...init,
    headers: { ...headers, ...init?.headers },
  });
  const body = await response.text();
  if (response.status !== expected) {
    throw new Error(
      `${name}: expected ${expected}, got ${response.status}: ${body.slice(0, 300)}`
    );
  }
  console.log(`${name}: ${response.status} ok`);
  return body ? JSON.parse(body) : undefined;
}

const runId = `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
const email = `smoke-${runId}@example.com`;
const password = `smoke-password-${runId}`;

try {
  await request("health", "/health", {}, 200);
  const registered = await request(
    "register",
    "/v1/auth/register",
    {
      method: "POST",
      body: JSON.stringify({ email, password, displayName: "Smoke Test" }),
    },
    201
  );
  const session = await request(
    "login",
    "/v1/auth/login",
    { method: "POST", body: JSON.stringify({ email, password }) },
    200
  );
  if (!registered?.id || typeof session?.accessToken !== "string") {
    throw new Error("register/login response is missing id or accessToken");
  }
  console.log("smoke check passed");
} catch (error) {
  console.error(
    `smoke check failed: ${error instanceof Error ? error.message : error}`
  );
  process.exit(1);
}
