import { Injectable, Logger } from "@nestjs/common";

type SessionEndedListener = (sessionId: string) => void;

/**
 * Tells other modules that an Auth Session has ended before its deadline (today:
 * logout), so anything they keep open for that session can stop at once. A module
 * holding a long-lived connection (the WebSocket gateway) listens here; requests
 * need nothing, because every request checks the session again.
 *
 * In-process and synchronous: the MVP runs a single API instance.
 */
@Injectable()
export class AuthSessionEvents {
  private readonly logger = new Logger(AuthSessionEvents.name);
  private readonly listeners = new Set<SessionEndedListener>();

  /** Returns a function that removes the listener. */
  onSessionEnded(listener: SessionEndedListener): () => void {
    this.listeners.add(listener);
    return () => this.listeners.delete(listener);
  }

  /** Call only after the session's end is committed. Never throws. */
  sessionEnded(sessionId: string) {
    for (const listener of [...this.listeners]) {
      try {
        listener(sessionId);
      } catch (error) {
        // The session is already ended; a failing listener must not fail logout.
        this.logger.error(`Session-ended listener failed: ${String(error)}`);
      }
    }
  }
}
