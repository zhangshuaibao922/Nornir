# Root Dockerfile for 1-click Google Cloud Run / Antigravity Apps deployment
FROM node:20-slim

WORKDIR /app

COPY --chown=node:node website/package.json website/server.mjs website/index.html website/privacy.html website/support.html website/styles.css website/app.js website/robots.txt ./
COPY --chown=node:node website/assets ./assets
COPY --chown=node:node website/downloads ./downloads

ENV NODE_ENV=production
ENV PORT=8080

EXPOSE 8080

USER node

CMD ["node", "server.mjs"]
