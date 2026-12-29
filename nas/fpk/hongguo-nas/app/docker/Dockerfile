# syntax=docker/dockerfile:1
FROM node:22-bookworm-slim

# Linux ffmpeg for ByteVC2/HEVC transcoding and remuxing
RUN apt-get update \
    && apt-get install -y --no-install-recommends ffmpeg ca-certificates tzdata libheif-examples \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app

ENV NODE_ENV=production \
    PORT=8899 \
    HOST=0.0.0.0 \
    HONGGUO_PUBLIC_ACCESS=1 \
    HONGGUO_DATA_DIR=/data \
    HONGGUO_LOG_DIR=/data/logs \
    HONGGUO_BVC2_FFMPEG=/usr/bin/ffmpeg \
    CACHE_TTL_MINUTES=30 \
    PREFETCH_NEXT=2 \
    CACHE_MAX_GB=20

COPY package.json package-lock.json ./
RUN npm ci --omit=dev --no-audit --no-fund

COPY src ./src

RUN mkdir -p /data /data/logs
VOLUME ["/data"]
EXPOSE 8899

HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD node -e "fetch('http://127.0.0.1:' + (process.env.PORT || 8899) + '/api/system/version').then(r => process.exit(r.ok ? 0 : 1)).catch(() => process.exit(1))"

CMD ["node", "src/server/bootstrap.js"]
