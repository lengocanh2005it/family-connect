/**
 * ListMyActiveSharesUseCase – W3-H4 (T11 reconciliation)
 *
 * Layer: application  (NestJS @Injectable only; NO Prisma/HTTP imports)
 *
 * The app calls this after sign-in or a restart to reconcile its saved
 * "I am sharing" state with the server, which is the source of truth.
 *
 * Rules:
 *   1. Only shares owned by the caller (id from the JWT). No family id is
 *      taken from the request, so another family's shares cannot be reached.
 *   2. Only ACTIVE shares whose expiry is still in the future on the server
 *      clock (a share the server already stopped or expired is never
 *      reported, so a new login cannot turn it back on).
 */

import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  LocationShareRepository,
  ShareRecord,
} from "./location-share.repository.js";

@Injectable()
export class ListMyActiveSharesUseCase {
  constructor(
    private readonly clock: Clock,
    private readonly shares: LocationShareRepository
  ) {}

  execute(callerId: string): Promise<ShareRecord[]> {
    return this.shares.listActiveByOwner(callerId, this.clock.now());
  }
}
