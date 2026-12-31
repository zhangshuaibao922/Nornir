FROM node:20-slim

WORKDIR /app

COPY --chown=node:node package.json server.mjs index.html privacy.html support.html styles.css app.js robots.txt ./
COPY --chown=node:node assets ./assets
COPY --chown=node:node downloads ./downloads

ENV NODE_ENV=production
ENV PORT=8080

EXPOSE 8080

USER node

CMD ["node", "server.mjs"]
