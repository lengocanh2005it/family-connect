import { Injectable } from "@nestjs/common";
import {
  TransactionContext,
  TransactionOptions,
  TransactionRunner,
} from "../../shared/transaction-runner.js";
import { PrismaService } from "./prisma.service.js";

@Injectable()
export class PrismaTransactionRunner extends TransactionRunner {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  run<T>(
    work: (transaction: TransactionContext) => Promise<T>,
    options?: TransactionOptions
  ): Promise<T> {
    return this.prisma.$transaction(
      (transaction) => work(transaction as unknown as TransactionContext),
      options
    );
  }
}
