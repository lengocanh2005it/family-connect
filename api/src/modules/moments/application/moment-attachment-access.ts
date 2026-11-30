import { Injectable } from "@nestjs/common";
import { NotFoundError } from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  AttachmentAccess,
  type AttachmentVerdict,
} from "../../media/application/attachment-access.js";
import { MomentRepository } from "./moment.repository.js";

/**
 * Who may download a moment's photo (F11, F12): every active member of the
 * moment's family while the moment exists. Once it is deleted, nobody.
 * Registered with the media module's AttachmentAccessRegistry in MomentsModule.
 */
@Injectable()
export class MomentAttachmentAccess extends AttachmentAccess {
  constructor(
    private readonly moments: MomentRepository,
    private readonly familyAccess: FamilyAccessPolicy
  ) {
    super();
  }

  async canRead(mediaId: string, userId: string): Promise<AttachmentVerdict> {
    const moment = await this.moments.findByMedia(mediaId);
    if (!moment) return "NOT_ATTACHED";
    if (moment.deleted) return "DENIED";
    try {
      await this.familyAccess.getFamilyForActiveMember(userId, moment.familyId);
      return "ALLOWED";
    } catch (error) {
      if (error instanceof NotFoundError) return "DENIED";
      throw error;
    }
  }
}
