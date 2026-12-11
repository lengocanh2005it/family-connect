import { Module } from "@nestjs/common";
import { SyncClock, SyncCursors } from "../../shared/sync-cursor.js";
import { TransactionRunner } from "../../shared/transaction-runner.js";
import { PrismaService } from "./prisma.service.js";
import { PrismaSyncClock } from "./prisma-sync-clock.js";
import { PrismaTransactionRunner } from "./prisma-transaction.runner.js";

@Module({
  providers: [
    PrismaService,
    { provide: TransactionRunner, useClass: PrismaTransactionRunner },
    { provide: SyncClock, useClass: PrismaSyncClock },
    {
      provide: SyncCursors,
      inject: [SyncClock],
      useFactory: (clock: SyncClock) => new SyncCursors(clock),
    },
  ],
  exports: [PrismaService, TransactionRunner, SyncCursors],
})
export class PrismaModule {}
