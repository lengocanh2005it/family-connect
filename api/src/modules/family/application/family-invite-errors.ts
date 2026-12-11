import { ConflictError, GoneError } from "../../../shared/domain-error.js";

export class InviteUnavailableError extends GoneError {
  override readonly code = "INVITE_UNAVAILABLE";
}

export class InviteAlreadyUsedError extends ConflictError {
  override readonly code = "INVITE_ALREADY_USED";

  constructor() {
    super("Family Invite already used");
  }
}
