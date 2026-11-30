import { Global, Module } from "@nestjs/common";
import {
  FamilyRoomEviction,
  HintPublisher,
  SessionDisconnector,
} from "./application/hint-publisher.js";
import { RealtimeHub } from "./application/realtime-hub.js";

/**
 * Global so any module can inject `HintPublisher`, `FamilyRoomEviction` or
 * `SessionDisconnector` without importing `RealtimeModule`, which imports
 * `FamilyModule` (that would be a cycle once revocation in the family module
 * calls `FamilyRoomEviction`).
 */
@Global()
@Module({
  providers: [
    RealtimeHub,
    { provide: HintPublisher, useExisting: RealtimeHub },
    { provide: FamilyRoomEviction, useExisting: RealtimeHub },
    { provide: SessionDisconnector, useExisting: RealtimeHub },
  ],
  exports: [
    RealtimeHub,
    HintPublisher,
    FamilyRoomEviction,
    SessionDisconnector,
  ],
})
export class RealtimeHubModule {}
