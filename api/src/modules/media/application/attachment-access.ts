import { Injectable } from "@nestjs/common";

/**
 * What a module that attaches media (chat now, Moments later) says about one
 * reader:
 * - ALLOWED: the media is attached there and the reader may see it,
 * - DENIED: it is attached there, but not where the reader may look,
 * - NOT_ATTACHED: that module does not use this media.
 */
export type AttachmentVerdict = "ALLOWED" | "DENIED" | "NOT_ATTACHED";

/**
 * Port the media module defines and other modules implement, so media never
 * imports their code. Register an implementation with
 * AttachmentAccessRegistry from the implementing module's composition root.
 */
export abstract class AttachmentAccess {
  abstract canRead(mediaId: string, userId: string): Promise<AttachmentVerdict>;
  /**
   * The subset of `mediaIds` this module has attached anywhere, including to
   * content that was later deleted. The orphan cleanup deletes the rest.
   */
  abstract attachedAmong(mediaIds: string[]): Promise<string[]>;
}

/** Collects every module's AttachmentAccess. Exported by MediaModule. */
@Injectable()
export class AttachmentAccessRegistry {
  private readonly policies: AttachmentAccess[] = [];

  register(policy: AttachmentAccess): void {
    this.policies.push(policy);
  }

  /** False until an attaching module registers, so cleanup can refuse to run. */
  hasPolicies(): boolean {
    return this.policies.length > 0;
  }

  /** Media ids attached by any registered module. */
  async attachedAmong(mediaIds: string[]): Promise<Set<string>> {
    const attached = new Set<string>();
    for (const policy of this.policies) {
      for (const id of await policy.attachedAmong(mediaIds)) attached.add(id);
    }
    return attached;
  }

  /**
   * ALLOWED when any module lets the reader see the media; DENIED when it is
   * attached somewhere but nowhere the reader may look; NOT_ATTACHED otherwise.
   */
  async verdict(mediaId: string, userId: string): Promise<AttachmentVerdict> {
    let attached = false;
    for (const policy of this.policies) {
      const verdict = await policy.canRead(mediaId, userId);
      if (verdict === "ALLOWED") return "ALLOWED";
      if (verdict === "DENIED") attached = true;
    }
    return attached ? "DENIED" : "NOT_ATTACHED";
  }
}
