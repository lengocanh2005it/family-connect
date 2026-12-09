export abstract class RealtimeEvictionPort {
  abstract evictFromFamily(userId: string, familyId: string): Promise<void>;
}
