FROM node:26.13.0-bookworm-slim AS build
WORKDIR /usr/src/app
COPY package*.json ./
RUN npm ci
COPY . .
RUN npm exec --no -- swagger-jsdoc -d swaggerDef.js ./src/api/*.ts ./src/to/*.ts -o swagger.json
RUN npm run build
RUN npm prune --omit=dev

FROM node:26.13.0-bookworm-slim AS release
WORKDIR /usr/src/app
ENV NODE_ENV=production
COPY --from=build /usr/src/app/node_modules ./node_modules
COPY --from=build /usr/src/app/build ./build
COPY --from=build /usr/src/app/swagger.json swagger.json
EXPOSE 3905
USER node
ENTRYPOINT ["node", "./build/src/config/server/index.js"]