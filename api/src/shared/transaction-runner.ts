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
   * The data is committed by then, so an error the callback throws is logged
   * under `event` (for example "notification.created", never a payload) and
   * never reaches the caller.
   */
  abstract afterCommit(
    transaction: TransactionContext | undefined,
    callback: () => void,
    event: string
  ): void;
}
