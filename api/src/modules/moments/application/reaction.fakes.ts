/** In-memory reactions for unit tests; they live on InMemoryMoments rows. */
import type { ReactionType } from "../domain/reaction.js";
import type { InMemoryMoments } from "./moment.fakes.js";
import { ReactionRepository } from "./reaction.repository.js";

export class InMemoryReactions extends ReactionRepository {
  constructor(private readonly moments: InMemoryMoments) {
    super();
  }

  set(momentId: string, userId: string, type: ReactionType) {
    const moment = this.row(momentId);
    moment.reactions = [
      ...moment.reactions.filter((r) => r.userId !== userId),
      { userId, type },
    ];
    return Promise.resolve();
  }

  remove(momentId: string, userId: string) {
    const moment = this.row(momentId);
    moment.reactions = moment.reactions.filter((r) => r.userId !== userId);
    return Promise.resolve();
  }

  private row(momentId: string) {
    const moment = this.moments.rows.find((m) => m.id === momentId);
    if (!moment) throw new Error(`No moment ${momentId}`);
    return moment;
  }
}
