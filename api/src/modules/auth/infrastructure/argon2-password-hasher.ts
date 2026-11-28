import { Injectable, type OnModuleInit } from "@nestjs/common";
import { argon2id, hash, verify } from "argon2";
import { randomBytes } from "node:crypto";
import { PasswordHasher } from "../application/password-hasher.js";

@Injectable()
export class Argon2PasswordHasher
  extends PasswordHasher
  implements OnModuleInit
{
  private dummyHash!: string;

  async onModuleInit() {
    this.dummyHash = await this.hash(randomBytes(32).toString("base64url"));
  }

  hash(input: string) {
    return hash(input, {
      type: argon2id,
      memoryCost: 19 * 1024,
      timeCost: 2,
      parallelism: 1,
    });
  }

  async verify(input: string, storedHash?: string) {
    const knownHash = storedHash?.startsWith("$argon2id$")
      ? storedHash
      : undefined;
    const valid = await verify(knownHash ?? this.dummyHash, input);
    return knownHash !== undefined && valid;
  }
}
