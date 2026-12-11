/**
 * In-memory fakes for location unit tests.
 *
 * These fakes live in the application layer test file; they implement the
 * abstract ports without any database or NestJS wiring.
 */

import { Clock } from "../../../shared/clock.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import {
  FamilyRepository,
  FamilySummary,
} from "../../family/application/family.repository.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import type { FamilyRole } from "../../family/application/family-management.repository.js";
import {
  LocationShareRepository,
  SampleRecord,
  ShareRecord,
  ShareWithSample,
} from "./location-share.repository.js";
import type {
  TransactionContext,
  TransactionOptions,
} from "../../../shared/transaction-runner.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";

// ── FakeClock ─────────────────────────────────────────────────────────────

export class FakeClock extends Clock {
  private _now: Date;

  constructor(now: Date = new Date("2026-11-27T10:00:00.000Z")) {
    super();
    this._now = now;
  }

  now(): Date {
    return this._now;
  }

  advance(ms: number): void {
    this._now = new Date(this._now.getTime() + ms);
  }

  set(date: Date): void {
    this._now = date;
  }
}

// ── FakeIdGenerator ───────────────────────────────────────────────────────

export class FakeIdGenerator extends IdGenerator {
  private _counter = 0;

  next(): string {
    return `id-${++this._counter}`;
  }
}

// ── FakeFamilyRepository ──────────────────────────────────────────────────

export class FakeFamilyRepository extends FamilyRepository {
  /** Map: familyId → Set of active memberIds */
  private readonly _members: Map<string, Set<string>> = new Map();

  addMember(familyId: string, userId: string): void {
    if (!this._members.has(familyId)) {
      this._members.set(familyId, new Set());
    }
    this._members.get(familyId)!.add(userId);
  }

  removeMember(familyId: string, userId: string): void {
    this._members.get(familyId)?.delete(userId);
  }

  findForActiveMember(
    familyId: string,
    profileId: string
  ): Promise<FamilySummary | null> {
    const members = this._members.get(familyId);
    if (!members || !members.has(profileId)) return Promise.resolve(null);
    return Promise.resolve({ id: familyId, name: `Family-${familyId}` });
  }

  lockFamily(_tx: TransactionContext, familyId: string): Promise<boolean> {
    return Promise.resolve(this._members.has(familyId));
  }

  lockProfile(_tx: TransactionContext, _profileId: string): Promise<void> {
    return Promise.resolve();
  }

  findActiveMembershipRole(
    _tx: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<FamilyRole | null> {
    const members = this._members.get(familyId);
    return Promise.resolve(members?.has(profileId) ? "MEMBER" : null);
  }
}

// ── FakeLocationShareRepository ───────────────────────────────────────────

export class FakeLocationShareRepository extends LocationShareRepository {
  private readonly _byId: Map<string, ShareRecord> = new Map();
  private readonly _byCommandId: Map<string, ShareRecord> = new Map();
  /** samples: keyed by `${shareId}::${clientSampleId}` */
  private readonly _samplesByClientId: Map<string, SampleRecord> = new Map();
  /** latest sample per shareId */
  private readonly _latestSampleByShare: Map<string, SampleRecord> = new Map();

  findByCommandId(commandId: string): Promise<ShareRecord | null> {
    return Promise.resolve(this._byCommandId.get(commandId) ?? null);
  }

  findById(id: string): Promise<ShareRecord | null> {
    return Promise.resolve(this._byId.get(id) ?? null);
  }

  findByIdForUpdate(
    id: string,
    _tx: TransactionContext
  ): Promise<ShareRecord | null> {
    return this.findById(id);
  }

  create(
    data: {
      id: string;
      familyId: string;
      ownerUserId: string;
      commandId: string;
      expiresAt: Date;
      startedAt: Date;
      visibilityMode: "FAMILY" | "RECIPIENTS";
      recipients: string[];
    },
    _tx?: TransactionContext
  ): Promise<ShareRecord> {
    if (this._byCommandId.has(data.commandId)) {
      // Simulate the unique-constraint error from the DB
      const err = new Error("COMMAND_ID_CONFLICT");
      return Promise.reject(err);
    }
    const record: ShareRecord = {
      id: data.id,
      familyId: data.familyId,
      ownerUserId: data.ownerUserId,
      state: "ACTIVE",
      visibilityMode: data.visibilityMode,
      commandId: data.commandId,
      startedAt: data.startedAt,
      expiresAt: data.expiresAt,
      revokedAt: null,
      recipients: data.recipients,
      lastSeq: -1,
    };
    this._byId.set(record.id, record);
    this._byCommandId.set(record.commandId, record);
    return Promise.resolve(record);
  }

  stop(
    shareId: string,
    revokedAt: Date,
    _tx?: TransactionContext
  ): Promise<ShareRecord> {
    const existing = this._byId.get(shareId);
    if (!existing) {
      return Promise.reject(new Error(`Share ${shareId} not found`));
    }
    if (existing.state !== "ACTIVE") {
      return Promise.resolve(existing);
    }
    const updated: ShareRecord = { ...existing, state: "STOPPED", revokedAt };
    this._byId.set(shareId, updated);
    this._byCommandId.set(existing.commandId, updated);
    return Promise.resolve(updated);
  }

  updateRecipients(
    data: {
      shareId: string;
      visibilityMode: "FAMILY" | "RECIPIENTS";
      recipients?: string[];
    },
    _tx?: TransactionContext
  ): Promise<ShareRecord> {
    const existing = this._byId.get(data.shareId);
    if (!existing) {
      return Promise.reject(new Error(`Share ${data.shareId} not found`));
    }
    const updated: ShareRecord = {
      ...existing,
      visibilityMode: data.visibilityMode,
      recipients:
        data.visibilityMode === "FAMILY"
          ? []
          : data.recipients !== undefined
            ? [...data.recipients]
            : [...existing.recipients],
    };
    this._byId.set(data.shareId, updated);
    this._byCommandId.set(existing.commandId, updated);
    return Promise.resolve(updated);
  }

  // ── Sample methods ──────────────────────────────────────────────────────

  upsertSample(data: {
    id: string;
    shareId: string;
    clientSampleId: string;
    seq: number;
    lat: number;
    lon: number;
    accuracyM: number;
    capturedAt: Date;
    receivedAt: Date;
    batteryPct?: number;
  }): Promise<SampleRecord | null> {
    // Dedup: same clientSampleId already exists → return existing (idempotent)
    const dedupKey = `${data.shareId}::${data.clientSampleId}`;
    const existing = this._samplesByClientId.get(dedupKey);
    if (existing) {
      return Promise.resolve(existing);
    }

    // Seq guard: stale seq → silently skip
    const share = this._byId.get(data.shareId);
    if (!share || data.seq <= share.lastSeq) {
      return Promise.resolve(null);
    }

    // Insert sample and update lastSeq atomically
    const sample: SampleRecord = {
      id: data.id,
      shareId: data.shareId,
      clientSampleId: data.clientSampleId,
      seq: data.seq,
      lat: data.lat,
      lon: data.lon,
      accuracyM: data.accuracyM,
      capturedAt: data.capturedAt,
      receivedAt: data.receivedAt,
      batteryPct: data.batteryPct ?? null,
    };
    this._samplesByClientId.set(dedupKey, sample);
    this._latestSampleByShare.set(data.shareId, sample);

    // Update lastSeq on the share record
    const updatedShare: ShareRecord = { ...share, lastSeq: data.seq };
    this._byId.set(data.shareId, updatedShare);
    this._byCommandId.set(share.commandId, updatedShare);

    return Promise.resolve(sample);
  }

  listFamilySharesForRecipient(
    familyId: string,
    callerId: string
  ): Promise<ShareWithSample[]> {
    const result: ShareWithSample[] = [];
    for (const share of this._byId.values()) {
      if (share.familyId !== familyId) continue;
      if (share.state !== "ACTIVE") continue;

      // Recipient filter
      const visible =
        share.visibilityMode === "FAMILY" ||
        share.recipients.includes(callerId);
      if (!visible) continue;

      const latestSample = this._latestSampleByShare.get(share.id) ?? null;
      result.push({ share, latestSample, quickStatus: null });
    }
    return Promise.resolve(result);
  }

  async revokeActiveSharesForMember(
    _tx: TransactionContext,
    familyId: string,
    ownerUserId: string,
    revokedAt: Date
  ): Promise<void> {
    for (const [id, share] of this._byId) {
      if (
        share.familyId === familyId &&
        share.ownerUserId === ownerUserId &&
        share.state === "ACTIVE" &&
        share.revokedAt === null
      ) {
        const updated = { ...share, state: "STOPPED", revokedAt };
        this._byId.set(id, updated);
        this._byCommandId.set(share.commandId, updated);
      }
    }
  }

  async removeMemberFromRecipients(
    _tx: TransactionContext,
    familyId: string,
    recipientUserId: string
  ): Promise<void> {
    for (const [id, share] of this._byId) {
      if (share.familyId !== familyId) continue;
      const updated = {
        ...share,
        recipients: share.recipients.filter((r) => r !== recipientUserId),
      };
      this._byId.set(id, updated);
      this._byCommandId.set(share.commandId, updated);
    }
  }

  async expireDueShares(now: Date, limit: number): Promise<number> {
    let affected = 0;
    for (const [id, share] of this._byId) {
      if (affected >= limit) break;
      if (
        share.state !== "ACTIVE" ||
        share.expiresAt.getTime() > now.getTime()
      ) {
        continue;
      }
      const updated = { ...share, state: "EXPIRED" };
      this._byId.set(id, updated);
      this._byCommandId.set(share.commandId, updated);
      affected += 1;
    }
    return affected;
  }

  async deleteSamplesReceivedBefore(
    receivedBefore: Date,
    limit: number
  ): Promise<number> {
    let affected = 0;
    for (const [key, sample] of this._samplesByClientId) {
      if (affected >= limit) break;
      if (sample.receivedAt.getTime() >= receivedBefore.getTime()) continue;
      this._samplesByClientId.delete(key);
      if (this._latestSampleByShare.get(sample.shareId)?.id === sample.id) {
        this._latestSampleByShare.delete(sample.shareId);
        const remaining = [...this._samplesByClientId.values()]
          .filter((candidate) => candidate.shareId === sample.shareId)
          .sort((a, b) => b.seq - a.seq)[0];
        if (remaining) this._latestSampleByShare.set(sample.shareId, remaining);
      }
      affected += 1;
    }
    return affected;
  }

  _sampleIds(): string[] {
    return [...this._samplesByClientId.values()]
      .map((sample) => sample.id)
      .sort((a, b) => a.localeCompare(b));
  }

  /** Test helper: directly insert a pre-built record (bypass create logic). */
  _seed(record: ShareRecord): void {
    this._byId.set(record.id, record);
    this._byCommandId.set(record.commandId, record);
  }

  /** Test helper: directly seed a sample record. */
  _seedSample(sample: SampleRecord): void {
    const key = `${sample.shareId}::${sample.clientSampleId}`;
    this._samplesByClientId.set(key, sample);
    const existing = this._latestSampleByShare.get(sample.shareId);
    if (!existing || sample.seq > existing.seq) {
      this._latestSampleByShare.set(sample.shareId, sample);
    }
  }
}

// ── FakeTransactionRunner ─────────────────────────────────────────────────

export class FakeTransactionRunner extends TransactionRunner {
  async run<T>(
    work: (transaction: TransactionContext) => Promise<T>,
    _options?: TransactionOptions
  ): Promise<T> {
    return work({} as TransactionContext);
  }
}

// ── Factory helpers ───────────────────────────────────────────────────────

/**
 * Build a FamilyAccessPolicy backed by a FakeFamilyRepository.
 * Returns both so tests can add members.
 */
export function buildFakeAccessPolicy(): {
  familyRepo: FakeFamilyRepository;
  familyAccess: FamilyAccessPolicy;
} {
  const familyRepo = new FakeFamilyRepository();
  const familyAccess = new FamilyAccessPolicy(familyRepo);
  return { familyRepo, familyAccess };
}
