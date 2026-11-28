import {
  CanActivate,
  ExecutionContext,
  Injectable,
  SetMetadata,
} from "@nestjs/common";
import { AppUpdateRequiredError } from "./app-update-required.error.js";

const VERSION_PATTERN = /^\d+\.\d+\.\d+/;
const skipMinimumAppVersion = Symbol("skipMinimumAppVersion");
export const SkipMinimumAppVersion = SetMetadata(skipMinimumAppVersion, true);

function compareVersions(left: string, right: string): number {
  const parts = (value: string) =>
    (value.match(/\d+/g) ?? []).slice(0, 3).map(Number);
  const leftParts = parts(left);
  const rightParts = parts(right);
  for (let index = 0; index < 3; index += 1) {
    const difference = (leftParts[index] ?? 0) - (rightParts[index] ?? 0);
    if (difference !== 0) return difference;
  }
  return 0;
}

type VersionRequest = {
  url?: string;
  headers?: Record<string, unknown>;
};

// 6.7.4: every request carries X-Client-Platform and X-Client-Version; old builds get 426 APP_UPDATE_REQUIRED.
@Injectable()
export class MinAppVersionGuard implements CanActivate {
  private readonly minimum = process.env.MIN_SUPPORTED_APP_VERSION;

  canActivate(context: ExecutionContext): boolean {
    if (!this.minimum) return true;
    if (Reflect.getMetadata(skipMinimumAppVersion, context.getHandler()))
      return true;
    const request = context.switchToHttp().getRequest<VersionRequest>();
    if (request.url?.startsWith("/health")) return true;

    const platform = request.headers?.["x-client-platform"];
    const version = request.headers?.["x-client-version"];
    if (
      platform === "android" &&
      typeof version === "string" &&
      VERSION_PATTERN.test(version) &&
      compareVersions(version, this.minimum) >= 0
    ) {
      return true;
    }

    throw new AppUpdateRequiredError(
      `Minimum supported version is ${this.minimum}`
    );
  }
}
