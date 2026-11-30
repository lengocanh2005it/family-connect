import { Module } from "@nestjs/common";
import { SyncClock, SyncCursors } from "../../shared/sync-cursor.js";
import { TransactionRunner } from "../../shared/transaction-runner.js";
import { requireEnv } from "../config/require-env.js";
import { PrismaService } from "./prisma.service.js";
import { PrismaSyncClock } from "./prisma-sync-clock.js";
import { PrismaTransactionRunner } from "./prisma-transaction.runner.js";

@Module({
  providers: [
    PrismaService,
    { provide: TransactionRunner, useClass: PrismaTransactionRunner },
    { provide: SyncClock, useClass: PrismaSyncClock },
    {
      // Keyed from JWT_SECRET: rotating it only makes clients resync from
      // scratch after a 400 SYNC_CURSOR_INVALID.
      provide: SyncCursors,
      inject: [SyncClock],
      useFactory: (clock: SyncClock) =>
        new SyncCursors(requireEnv("JWT_SECRET"), clock),
    },
  ],
  exports: [PrismaService, TransactionRunner, SyncClock, SyncCursors],
})
export class PrismaModule {}
