# syntax=docker/dockerfile:1
#
# Targets:
#   runtime (default) - the API: compiled dist + production node_modules, runs as `node`.
#   migrate           - one-off job: `prisma migrate deploy`. Kept out of the runtime image
#                       so the API image carries no Prisma CLI or migration engine, and the
#                       deploy can stop before the new API starts if a migration fails.
#
# Bun only installs and builds; Node runs the app (Nest ws/decorator edge cases on Bun).
# All stages use Debian (glibc) so native prebuilds (argon2) and Prisma engines fetched in
# the build stages match the runtime.

FROM oven/bun:1 AS build
WORKDIR /app
COPY package.json bun.lock ./
# --ignore-scripts: postinstall (prisma generate) needs the schema, which is copied below
RUN bun install --frozen-lockfile --ignore-scripts
COPY . .
RUN bun run prisma:generate
RUN bun run build

FROM oven/bun:1 AS deps
WORKDIR /app
COPY package.json bun.lock ./
RUN bun install --frozen-lockfile --production --ignore-scripts

FROM node:22-bookworm-slim AS migrate
# The Prisma schema engine needs OpenSSL to detect its platform.
RUN apt-get update \
 && apt-get install -y --no-install-recommends openssl \
 && rm -rf /var/lib/apt/lists/*
WORKDIR /app
ENV NODE_ENV=production
COPY --from=build --chown=node:node /app/node_modules ./node_modules
COPY --chown=node:node package.json prisma.config.ts ./
COPY --chown=node:node prisma ./prisma
USER node
# Fetch the schema engine now (install ran with --ignore-scripts), so the job
# never downloads binaries on the server.
RUN node node_modules/prisma/build/index.js --version
# DATABASE_URL is passed at run time.
ENTRYPOINT ["node", "node_modules/prisma/build/index.js"]
CMD ["migrate", "deploy"]

FROM node:22-bookworm-slim AS runtime
WORKDIR /app
ENV NODE_ENV=production \
    PORT=3000
COPY --from=deps --chown=node:node /app/node_modules ./node_modules
COPY --from=build --chown=node:node /app/node_modules/.prisma ./node_modules/.prisma
COPY --from=build --chown=node:node /app/dist ./dist
COPY --chown=node:node package.json ./
# Mount point for the media volume; a new named volume inherits this ownership.
RUN mkdir -p /app/media && chown node:node /app/media
USER node
EXPOSE 3000
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD ["node", "-e", "fetch('http://127.0.0.1:'+(process.env.PORT||3000)+'/health').then(r=>process.exit(r.ok?0:1)).catch(()=>process.exit(1))"]
CMD ["node", "dist/main.js"]
