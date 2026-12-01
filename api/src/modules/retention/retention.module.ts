import { Module } from "@nestjs/common";
import { ScheduleModule } from "@nestjs/schedule";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { RetentionStore } from "./application/retention.ports.js";
import { RunRetentionUseCase } from "./application/run-retention.use-case.js";
import { PrismaRetentionStore } from "./infrastructure/prisma-retention.store.js";
import { RetentionScheduler } from "./presentation/retention.scheduler.js";

/** W3-N3 (#51): scheduled deletion of data past its retention age. */
@Module({
  imports: [ScheduleModule.forRoot(), PrismaModule],
  providers: [
    RunRetentionUseCase,
    RetentionScheduler,
    { provide: RetentionStore, useClass: PrismaRetentionStore },
  ],
  exports: [RunRetentionUseCase],
})
export class RetentionModule {}
