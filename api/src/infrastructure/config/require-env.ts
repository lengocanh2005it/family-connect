// Validate required configuration at the process trust boundary.
export function requireEnv(name: string): string {
  const value = process.env[name];
  if (!value) throw new Error(`${name} is not set`);
  return value;
}

/** HS256 keys shorter than the 256-bit hash output can be brute-forced offline. */
const MIN_SECRET_BYTES = 32;

// Validate a signing secret's strength; the error never includes the value.
export function requireSecret(name: string): string {
  const value = requireEnv(name);
  if (Buffer.byteLength(value, "utf8") < MIN_SECRET_BYTES) {
    throw new Error(`${name} must be at least ${MIN_SECRET_BYTES} bytes`);
  }
  return value;
}
