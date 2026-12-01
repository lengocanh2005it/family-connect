// Opaque unit-of-work context. Application code never imports Prisma.
declare const transactionContextBrand: unique symbol;
export type TransactionContext = {
  readonly [transactionContextBrand]?: never;
};

export type TransactionOptions = { isolationLevel: "ReadCommitted" };

export abstract class TransactionRunner {
  abstract run<T>(
    work: (transaction: TransactionContext) => Promise<T>,
    options?: TransactionOptions
  ): Promise<T>;

  /**
   * Runs `callback` once `transaction` has committed, and never if it rolls
   * back. Without a transaction the write is already committed: runs now.
   */
  abstract afterCommit(
    transaction: TransactionContext | undefined,
    callback: () => void
  ): void;
}
