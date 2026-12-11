import WebSocket from "ws";

export type Frame = { event: string; data?: Record<string, unknown> };

/** A connected client that records every frame and waits for the next one. */
export class HintClient {
  readonly frames: Frame[] = [];
  private waiters: Array<() => void> = [];

  private constructor(readonly ws: WebSocket) {
    ws.on("message", (raw) => {
      this.frames.push(JSON.parse(raw.toString()) as Frame);
      for (const wake of this.waiters.splice(0)) wake();
    });
  }

  /** Opens a socket and resolves once the server has sent `ready`. */
  static async open(wsUrl: string, token: string): Promise<HintClient> {
    const ws = new WebSocket(wsUrl, {
      headers: { Authorization: `Bearer ${token}` },
    });
    const client = new HintClient(ws);
    await new Promise((resolve, reject) =>
      ws.once("open", resolve).once("error", reject)
    );
    await client.next((frame) => frame.event === "ready");
    return client;
  }

  async next(match: (frame: Frame) => boolean): Promise<Frame> {
    for (;;) {
      const found = this.frames.find(match);
      if (found) return found;
      await new Promise<void>((resolve) => this.waiters.push(resolve));
    }
  }

  hints() {
    return this.frames.filter((f) => f.event === "hint").map((f) => f.data!);
  }

  close() {
    this.ws.close();
  }
}
