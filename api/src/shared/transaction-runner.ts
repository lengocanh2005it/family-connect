// Opaque unit-of-work context. Application code never imports Prisma.
declare const transactionContextBrand: unique symbol;
export type TransactionContext = {
  readonly [transactionContextBrand]?: never;
};

export type TransactionOptions = {
  isolationLevel: "ReadCommitted" | "RepeatableRead";
};

export abstract class TransactionRunner {
  abstract run<T>(
    work: (transaction: TransactionContext) => Promise<T>,
    options?: TransactionOptions
  ): Promise<T>;
}
