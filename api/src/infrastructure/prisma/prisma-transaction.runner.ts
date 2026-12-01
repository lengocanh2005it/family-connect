import { Injectable, Logger } from "@nestjs/common";
import {
  TransactionContext,
  TransactionOptions,
  TransactionRunner,
} from "../../shared/transaction-runner.js";
import { PrismaService } from "./prisma.service.js";

type AfterCommit = { callback: () => void; event: string };

@Injectable()
export class PrismaTransactionRunner extends TransactionRunner {
  private readonly logger = new Logger(PrismaTransactionRunner.name);
  private readonly committed = new WeakMap<object, AfterCommit[]>();

  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async run<T>(
    work: (transaction: TransactionContext) => Promise<T>,
    options?: TransactionOptions
  ): Promise<T> {
    const callbacks: AfterCommit[] = [];
    const result = await this.prisma.$transaction((transaction) => {
      this.committed.set(transaction, callbacks);
      return work(transaction as unknown as TransactionContext);
    }, options);
    for (const callback of callbacks) this.runSafely(callback);
    return result;
  }

  afterCommit(
    transaction: TransactionContext | undefined,
    callback: () => void,
    event: string
  ): void {
    const callbacks = transaction && this.committed.get(transaction);
    if (callbacks) callbacks.push({ callback, event });
    else this.runSafely({ callback, event });
  }

  // The work is committed: a failing callback (a hint) must not fail the
  // request or skip the callbacks after it. Log the event type and the error
  // class only, never the error text, which may carry a payload.
  private runSafely({ callback, event }: AfterCommit): void {
    try {
      callback();
    } catch (error) {
      const kind = error instanceof Error ? error.name : typeof error;
      this.logger.error(`After-commit callback for ${event} failed (${kind})`);
    }
  }
}
