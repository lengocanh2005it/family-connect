import { Module } from "@nestjs/common";
import { MomentsModule } from "../moments/moments.module.js";
import { RealtimeModule } from "../realtime/realtime.module.js";
import { FamilyModule } from "./family.module.js";
import { FamilyCleanupWorker } from "./infrastructure/family-cleanup.worker.js";

/** Composition root for post-commit cleanup; kept out of FamilyModule to avoid a Family↔Moments cycle. */
@Module({
  imports: [FamilyModule, MomentsModule, RealtimeModule],
  providers: [FamilyCleanupWorker],
})
export class CleanupModule {}
