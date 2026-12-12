import { Injectable } from "@nestjs/common";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  DEFAULT_PAGE_LIMIT,
  MAX_PAGE_LIMIT,
  decodeCursor,
} from "../domain/moment-rules.js";
import { MomentPage, MomentRepository } from "./moment.repository.js";

export interface ListFamilyMomentsQuery {
  callerId: string;
  familyId: string;
  cursor?: string;
  limit?: number;
}

@Injectable()
export class ListFamilyMomentsUseCase {
  constructor(
    private readonly moments: MomentRepository,
    private readonly access: FamilyAccessPolicy
  ) {}

  async execute(query: ListFamilyMomentsQuery): Promise<MomentPage> {
    await this.access.getFamilyForActiveMember(query.callerId, query.familyId);

    const limit = Math.min(
      Math.max(query.limit ?? DEFAULT_PAGE_LIMIT, 1),
      MAX_PAGE_LIMIT
    );
    const cursor = query.cursor ? decodeCursor(query.cursor) : undefined;

    return this.moments.listByFamily(
      query.familyId,
      { cursor, limit },
      query.callerId
    );
  }
}
