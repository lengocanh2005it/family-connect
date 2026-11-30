import type { IncomingMessage } from "node:http";
import type { FastifyInstance } from "fastify";

// How much of a rejected body we are willing to read and throw away.
const MAX_DRAIN_BYTES = 8 * 1024 * 1024;
const MAX_DRAIN_MS = 5_000;

// Fastify rejects a body over bodyLimit (or with an unknown Content-Type) before
// reading it, replies with `Connection: close` and closes the socket. If the client
// is still uploading, the unread bytes make the kernel send a TCP reset, and the
// client (undici, OkHttp) sees ECONNRESET/EPIPE instead of our error envelope.
// Reading the rest of the body before replying lets the client finish its upload
// and then read the response. The caps keep a huge or slow upload from holding us.
export function drainRejectedBodies(fastify: FastifyInstance): void {
  fastify.addHook("onSend", async (request, _reply, payload) => {
    if (!request.raw.complete) await discardBody(request.raw);
    return payload;
  });
}

function discardBody(raw: IncomingMessage): Promise<void> {
  return new Promise((resolve) => {
    let received = 0;
    const finish = () => {
      clearTimeout(timer);
      raw.off("data", onData);
      raw.off("end", finish);
      raw.off("error", finish);
      raw.off("close", finish);
      resolve();
    };
    const onData = (chunk: Buffer) => {
      received += chunk.length;
      if (received > MAX_DRAIN_BYTES) finish();
    };
    const timer = setTimeout(finish, MAX_DRAIN_MS);
    raw.on("data", onData);
    raw.once("end", finish);
    raw.once("error", finish);
    raw.once("close", finish);
    raw.resume();
  });
}
