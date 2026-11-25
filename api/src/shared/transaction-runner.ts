export type TransactionContext = object;

export abstract class TransactionRunner {
  abstract run<T>(
    work: (transaction: TransactionContext) => Promise<T>
  ): Promise<T>;
}
