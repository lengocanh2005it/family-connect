import { Injectable } from "@nestjs/common";
import {
  TransactionContext,
  TransactionOptions,
  TransactionRunner,
} from "../../shared/transaction-runner.js";
import { PrismaService } from "./prisma.service.js";

@Injectable()
export class PrismaTransactionRunner extends TransactionRunner {
  private readonly committed = new WeakMap<object, (() => void)[]>();

  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async run<T>(
    work: (transaction: TransactionContext) => Promise<T>,
    options?: TransactionOptions
  ): Promise<T> {
    const callbacks: (() => void)[] = [];
    const result = await this.prisma.$transaction((transaction) => {
      this.committed.set(transaction, callbacks);
      return work(transaction as unknown as TransactionContext);
    }, options);
    for (const callback of callbacks) callback();
    return result;
  }

  afterCommit(
    transaction: TransactionContext | undefined,
    callback: () => void
  ): void {
    const callbacks = transaction && this.committed.get(transaction);
    if (callbacks) callbacks.push(callback);
    else callback();
  }
}
