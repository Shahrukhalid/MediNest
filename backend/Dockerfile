FROM node:20-alpine
WORKDIR /app
COPY package.json lib.js server.js ./
USER node
EXPOSE 8787
CMD ["node", "server.js"]
