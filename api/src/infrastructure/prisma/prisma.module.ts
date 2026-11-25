import { Global, Module } from "@nestjs/common";
import { TransactionRunner } from "../../shared/transaction-runner.js";
import { PrismaService } from "./prisma.service.js";
import { PrismaTransactionRunner } from "./prisma-transaction.runner.js";

@Global()
@Module({
  providers: [
    PrismaService,
    { provide: TransactionRunner, useClass: PrismaTransactionRunner },
  ],
  exports: [PrismaService, TransactionRunner],
})
export class PrismaModule {}
