CREATE TABLE "family_create_requests" (
    "profile_id" UUID NOT NULL,
    "request_id" UUID NOT NULL,
    "original_name" TEXT NOT NULL,
    "family_id" UUID,
    CONSTRAINT "family_create_requests_pkey" PRIMARY KEY ("profile_id", "request_id"),
    CONSTRAINT "family_create_requests_profile_id_fkey"
        FOREIGN KEY ("profile_id") REFERENCES "profiles"("id") ON DELETE CASCADE ON UPDATE CASCADE,
    CONSTRAINT "family_create_requests_family_id_fkey"
        FOREIGN KEY ("family_id") REFERENCES "families"("id") ON DELETE SET NULL ON UPDATE CASCADE
);

CREATE INDEX "family_create_requests_family_id_idx" ON "family_create_requests"("family_id");
