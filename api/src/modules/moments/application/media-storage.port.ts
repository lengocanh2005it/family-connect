import type { Readable } from "node:stream";

export abstract class MediaStoragePort {
  abstract save(buffer: Buffer, extension: string): Promise<string>;
  abstract openReadStream(storagePath: string): Promise<Readable>;
  abstract delete(storagePath: string): Promise<void>;
}
