import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import { ForbiddenError, NotFoundError } from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { NotificationPort } from "../../notifications/application/notification.port.js";
import {
  toCaption,
  toMomentAt,
  toPlace,
  type PlaceInput,
} from "../domain/moment-rules.js";
import { MomentRecord, MomentRepository } from "./moment.repository.js";

export type EditMomentInput = {
  /** undefined keeps the caption; null or blank removes it. */
  caption?: string | null;
  /** undefined keeps the place; null removes it. */
  place?: PlaceInput | null;
  momentAt?: Date;
};

/**
 * Loads a live moment the caller may see (404 otherwise, the same as an
 * unknown id) and checks the caller wrote it (403 for another member).
 */
async function requireOwnMoment(
  familyAccess: FamilyAccessPolicy,
  moments: MomentRepository,
  callerId: string,
  momentId: string
): Promise<MomentRecord> {
  const moment = await familyAccess.requireAccessible(
    moments.findForActiveMember(momentId, callerId)
  );
  if (moment.authorId !== callerId) {
    throw new ForbiddenError("Only the author can change this moment");
  }
  return moment;
}

/** W2-T4 (F12): the author edits caption, place or time. Photos stay. */
@Injectable()
export class EditMomentUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly moments: MomentRepository,
    private readonly clock: Clock
  ) {}

  async execute(
    callerId: string,
    momentId: string,
    input: EditMomentInput
  ): Promise<MomentRecord> {
    await requireOwnMoment(this.familyAccess, this.moments, callerId, momentId);
    const now = this.clock.now();
    const updated = await this.moments.update(
      momentId,
      {
        caption:
          input.caption === undefined ? undefined : toCaption(input.caption),
        place: input.place === undefined ? undefined : toPlace(input.place),
        momentAt:
          input.momentAt === undefined
            ? undefined
            : toMomentAt(input.momentAt, now),
      },
      now
    );
    // Deleted between the check and the write.
    if (!updated) throw new NotFoundError("Not found");
    return updated;
  }
}

/**
 * W2-T4 (F12): the author soft-deletes a moment. From then on the moment,
 * its photos and (later) its comments all answer 404.
 */
@Injectable()
export class DeleteMomentUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly moments: MomentRepository,
    private readonly clock: Clock,
    private readonly transactions: TransactionRunner,
    private readonly notifications: NotificationPort
  ) {}

  async execute(callerId: string, momentId: string): Promise<void> {
    await requireOwnMoment(this.familyAccess, this.moments, callerId, momentId);
    await this.transactions.run(async (tx) => {
      if (!(await this.moments.softDelete(momentId, this.clock.now(), tx))) {
        throw new NotFoundError("Not found");
      }
      // Comment rows point here through parent_id, so they go too (#43).
      await this.notifications.entityDeleted(momentId, tx);
    });
  }
}
