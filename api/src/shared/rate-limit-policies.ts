export const rateLimitDefaults = {
  LOGIN_IP: "20/300",
  LOGIN_EMAIL: "10/900",
  REGISTER_IP: "10/3600",
  INVITE_CLAIM_IP: "20/900",
  INVITE_CLAIM_PROFILE: "10/900",
  INVITE_CREATE_PROFILE: "20/900",
  INVITE_PREVIEW_IP: "20/900",
  INVITE_PREVIEW_PROFILE: "10/900",
} as const;

export type RateLimitPolicy = keyof typeof rateLimitDefaults;
