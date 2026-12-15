FROM node:22-alpine AS build
WORKDIR /src
RUN corepack enable
COPY package.json pnpm-lock.yaml ./
RUN pnpm install --frozen-lockfile
COPY . .
RUN pnpm build

FROM nginx:1.29-alpine
ENV BACKEND_URL=http://backend:8080
ENV AMAP_JS_KEY=
ENV AMAP_JS_SECURITY_CODE=
# 只替换指定的环境变量，保留 nginx 自己的 $host / $args 等变量
ENV NGINX_ENVSUBST_FILTER=BACKEND_URL|AMAP_JS_KEY|AMAP_JS_SECURITY_CODE
COPY nginx.conf /etc/nginx/templates/default.conf.template
COPY --from=build /src/dist /usr/share/nginx/html
EXPOSE 80
