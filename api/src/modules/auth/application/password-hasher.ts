export abstract class PasswordHasher {
  abstract hash(input: string): Promise<string>;
  abstract verify(input: string, storedHash?: string): Promise<boolean>;
}
