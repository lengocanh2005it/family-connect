import { Injectable } from "@nestjs/common";

/**
 * What a module that owns an attachment says about one caller.
 * NOT_ATTACHED means this module does not know the media at all.
 */
export type AttachmentDecision = "ALLOWED" | "DENIED" | "NOT_ATTACHED";

/**
 * Implemented by a module that attaches media to its own objects (chat first),
 * registered at startup. Media never imports that module, so there is no cycle.
 */
export abstract class AttachmentAccessChecker {
  abstract check(
    callerId: string,
    mediaId: string
  ): Promise<AttachmentDecision>;
}

@Injectable()
export class AttachmentAccessRegistry {
  private readonly checkers: AttachmentAccessChecker[] = [];

  register(checker: AttachmentAccessChecker): void {
    this.checkers.push(checker);
  }

  /** ALLOWED if any module allows the caller, else DENIED if one knows it. */
  async decide(callerId: string, mediaId: string): Promise<AttachmentDecision> {
    const decisions = await Promise.all(
      this.checkers.map((checker) => checker.check(callerId, mediaId))
    );
    if (decisions.includes("ALLOWED")) return "ALLOWED";
    if (decisions.includes("DENIED")) return "DENIED";
    return "NOT_ATTACHED";
  }
}
