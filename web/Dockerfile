# Static files behind nginx. The build runs outside (`npm run build`), so no
# npm package ever runs in the image. nginx.conf and config.json come from the
# deployment (deploy/components/web): one image serves every environment.
FROM nginxinc/nginx-unprivileged:1.31-alpine-slim@sha256:a8cb0f33d51fa107c96fd2bd3a71aaf564ec131e9d2bdf8700944f0ed8b170d7
USER root
# Fixes published after the base image was built.
RUN apk upgrade --no-cache && rm -f /etc/nginx/conf.d/default.conf /docker-entrypoint.d/*
USER 101
COPY dist /usr/share/nginx/html
