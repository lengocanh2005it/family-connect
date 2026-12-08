FROM oven/bun:1-alpine AS build
WORKDIR /app
COPY package.json bun.lock ./
# --ignore-scripts: postinstall (prisma generate) needs the schema, which is copied below
RUN bun install --frozen-lockfile --ignore-scripts
COPY . .
RUN bun run prisma:generate
RUN bun run build

FROM oven/bun:1-alpine AS deps
WORKDIR /app
COPY package.json bun.lock ./
RUN bun install --frozen-lockfile --production --ignore-scripts

# Node runs the app; bun only installs/builds (Nest ws/decorator edge cases on Bun runtime)
FROM node:22-alpine AS migrate
WORKDIR /app
COPY --from=build /app/node_modules ./node_modules
COPY --from=build /app/prisma ./prisma
COPY --from=build /app/prisma.config.ts ./prisma.config.ts
COPY --from=build /app/scripts ./scripts
COPY package.json ./
USER node
ENTRYPOINT ["node", "node_modules/prisma/build/index.js"]
CMD ["migrate", "deploy"]

FROM node:22-alpine AS runtime
WORKDIR /app
ENV NODE_ENV=production
COPY --from=deps /app/node_modules ./node_modules
COPY --from=build /app/dist ./dist
COPY --from=build /app/node_modules/.prisma ./node_modules/.prisma
COPY --from=build /app/scripts ./scripts
COPY package.json ./
EXPOSE 3000
RUN mkdir -p /app/var/media && chown node:node /app/var/media
USER node
CMD ["node", "dist/main.js"]
