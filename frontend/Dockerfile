FROM node:24-alpine AS build
ENV NEXT_TELEMETRY_DISABLED=1
WORKDIR /web
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build

# The pages are static files, Node is not needed at runtime. The proxy serves them.
FROM caddy:2.11.9-alpine
COPY --from=build /web/out /srv
