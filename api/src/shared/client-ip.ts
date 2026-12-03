import { isIP, SocketAddress } from "node:net";

export function parseTrustProxy(value: string | undefined): false | string[] {
  if (!value?.trim()) return false;

  const addresses = value.split(",").map((entry) => entry.trim());
  for (const entry of addresses) {
    const [address, prefix, extra] = entry.split("/");
    const family = isIP(address);
    if (
      !family ||
      address.includes("%") ||
      extra !== undefined ||
      (prefix !== undefined &&
        (!/^\d+$/.test(prefix) ||
          Number(prefix) < 0 ||
          Number(prefix) > (family === 4 ? 32 : 128)))
    ) {
      throw new Error(
        "TRUST_PROXY must be a comma-separated list of IPs or CIDRs"
      );
    }
  }
  return addresses;
}

export function clientIpKey(address: string): string {
  const family = isIP(address);
  if (family === 4) return address;
  if (family !== 6) return "unknown";

  const canonical = new SocketAddress({ address, family: "ipv6" }).address;
  if (canonical.startsWith("::ffff:") && isIP(canonical.slice(7)) === 4) {
    return canonical.slice(7);
  }
  const [before, after] = canonical.split("::");
  const left = before ? before.split(":") : [];
  const right = after ? after.split(":") : [];
  const zeros =
    after === undefined
      ? []
      : Array<string>(8 - left.length - right.length).fill("0");
  return `${[...left, ...zeros, ...right].slice(0, 4).join(":")}::/64`;
}
