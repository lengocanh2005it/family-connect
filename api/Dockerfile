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

# Node runs the app; bun only installs/builds (Nest ws/decorator edge cases on Bun runtime)
FROM node:22-alpine
WORKDIR /app
ENV NODE_ENV=production
COPY --from=deps /app/node_modules ./node_modules
COPY --from=build /app/dist ./dist
COPY --from=build /app/node_modules/.prisma ./node_modules/.prisma
COPY package.json ./
EXPOSE 3000
CMD ["node", "dist/main.js"]
