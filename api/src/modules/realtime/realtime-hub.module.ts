import { Global, Module } from "@nestjs/common";
import {
  ConversationRooms,
  FamilyRoomEviction,
  HintPublisher,
  SessionDisconnector,
} from "./application/hint-publisher.js";
import { RealtimeHub } from "./application/realtime-hub.js";

/**
 * Global so any module can inject `HintPublisher`, `ConversationRooms`,
 * `FamilyRoomEviction` or `SessionDisconnector` without importing
 * `RealtimeModule`, which imports `FamilyModule` and `ChatModule` (a cycle,
 * since chat publishes hints and family revocation calls `FamilyRoomEviction`).
 */
@Global()
@Module({
  providers: [
    RealtimeHub,
    { provide: ConversationRooms, useExisting: RealtimeHub },
    { provide: HintPublisher, useExisting: RealtimeHub },
    { provide: FamilyRoomEviction, useExisting: RealtimeHub },
    { provide: SessionDisconnector, useExisting: RealtimeHub },
  ],
  exports: [
    RealtimeHub,
    ConversationRooms,
    HintPublisher,
    FamilyRoomEviction,
    SessionDisconnector,
  ],
})
export class RealtimeHubModule {}
