# syntax=docker/dockerfile:1
# Build context: repository root (see docker-compose.yml), so that the shared
# content/profile.json is available at ../content during the build.

# ---------- Stage 1: build the static site ----------
FROM node:20-alpine AS build
WORKDIR /workspace/frontend

COPY frontend/package.json frontend/package-lock.json* ./
RUN --mount=type=cache,target=/root/.npm \
    if [ -f package-lock.json ]; then npm ci --no-audit --no-fund; else npm install --no-audit --no-fund; fi

COPY content/ /workspace/content/
COPY frontend/ ./
RUN npm run build

# ---------- Stage 1b: Pokédex live demo (Angular), served at /demos/pokedex/ ----------
FROM node:20-alpine AS pokedex
# Pinned commit of github.com/Ronald-Nguyen/Pokedex-Angular; bump to update the demo.
ARG POKEDEX_REF=15fc676c2b0eb35ea537dce78df4c99f5c9a99eb
WORKDIR /workspace
ADD https://codeload.github.com/Ronald-Nguyen/Pokedex-Angular/tar.gz/${POKEDEX_REF} /tmp/pokedex.tar.gz
RUN tar xzf /tmp/pokedex.tar.gz --strip-components=1 && rm /tmp/pokedex.tar.gz
# The repo's lockfile is out of sync with package.json, so npm ci would fail.
RUN --mount=type=cache,target=/root/.npm \
    npm install --no-audit --no-fund --ignore-scripts
RUN NG_CLI_ANALYTICS=false npx ng build --configuration production --base-href /demos/pokedex/

# ---------- Stage 1c: CoupleBubble web mockup (static HTML), served at /demos/couplebubble/ ----------
FROM alpine:3.20 AS couplebubble
# Pinned commit of github.com/Ronald-Nguyen/CoupleBubble; bump to update the demo.
ARG COUPLEBUBBLE_REF=2d60aa75c6a4ca9dc8d567d2683e0fb905ff960c
WORKDIR /workspace
ADD https://raw.githubusercontent.com/Ronald-Nguyen/CoupleBubble/${COUPLEBUBBLE_REF}/docs/mockup/index.html /workspace/couplebubble/index.html
RUN chmod 644 /workspace/couplebubble/index.html
# 3D room prototype (index.html + local three.js, no external requests), served at /demos/couplebubble3d/
ADD https://raw.githubusercontent.com/Ronald-Nguyen/CoupleBubble/${COUPLEBUBBLE_REF}/docs/mockup3d/index.html /workspace/couplebubble3d/index.html
ADD https://raw.githubusercontent.com/Ronald-Nguyen/CoupleBubble/${COUPLEBUBBLE_REF}/docs/mockup3d/lib/three.min.js /workspace/couplebubble3d/lib/three.min.js
RUN chmod 644 /workspace/couplebubble3d/index.html /workspace/couplebubble3d/lib/three.min.js

# ---------- Stage 1d: XR-Meeting Unity WebGL build, served at /demos/xr-meeting/ ----------
# Built by hand in Unity (see demos/README.md); falls back to a placeholder page.
FROM alpine:3.20 AS xrmeeting
COPY demos/ /tmp/demos/
RUN if [ -f /tmp/demos/xr-meeting/index.html ]; then cp -r /tmp/demos/xr-meeting /workspace-xr;     else cp -r /tmp/demos/xr-meeting-placeholder /workspace-xr; fi  && chmod -R a+rX /workspace-xr

# ---------- Stage 2: serve with Nginx ----------
FROM nginx:1.27-alpine
COPY frontend/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /workspace/frontend/dist /usr/share/nginx/html
COPY --from=pokedex /workspace/dist/pokedex/browser /usr/share/nginx/html/demos/pokedex
COPY --from=couplebubble /workspace/couplebubble /usr/share/nginx/html/demos/couplebubble
COPY --from=couplebubble /workspace/couplebubble3d /usr/share/nginx/html/demos/couplebubble3d
COPY --from=xrmeeting /workspace-xr /usr/share/nginx/html/demos/xr-meeting
EXPOSE 80
HEALTHCHECK --interval=15s --timeout=5s --start-period=10s --retries=3 \
  CMD wget -q -O /dev/null http://127.0.0.1/ || exit 1
