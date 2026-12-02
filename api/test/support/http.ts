import type { TestUser } from "./fixtures.js";
import { clientHeaders } from "./test-app.js";

/** The body every hidden resource returns, so outsiders learn nothing. */
export const NOT_FOUND_BODY = { code: "NOT_FOUND", message: "Not found" };

/** Logs in through `POST /v1/auth/login` and returns the access token. */
export async function loginAs(url: string, user: TestUser): Promise<string> {
  const response = await fetch(`${url}/v1/auth/login`, {
    method: "POST",
    headers: { ...clientHeaders, "Content-Type": "application/json" },
    body: JSON.stringify({ email: user.email, password: user.password }),
  });
  if (response.status !== 200) {
    throw new Error(
      `loginAs(${user.email}) got ${response.status}: ${await response.text()}`
    );
  }
  const { accessToken } = (await response.json()) as { accessToken: string };
  return accessToken;
}

/**
 * Asserts the response is the outsider answer of Section 12.2: `404` with the
 * same body as a resource that does not exist.
 */
export async function expectOutsider404(response: Response): Promise<void> {
  expect(response.status).toBe(404);
  expect(await response.json()).toEqual(NOT_FOUND_BODY);
}
