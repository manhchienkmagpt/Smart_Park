FROM node:22-alpine AS build
WORKDIR /web
COPY package*.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run typecheck && npm run build
FROM nginx:1.27.3-alpine
COPY --from=build /web/dist/ /usr/share/nginx/html/
