# Dropline frontend image (P1-18): build Angular with Node, serve the static files with nginx.

# ---- build stage: Node + node_modules, thrown away after the build ----
FROM node:24-alpine AS build
WORKDIR /app

# Dependency manifests first: this layer (and the slow npm ci) stays cached until they change.
COPY package.json package-lock.json ./
# ci = install exactly the lockfile, fail if it doesn't match package.json
RUN npm ci --no-audit --no-fund

# Sources second: a code change only re-runs the build below.
COPY . .
# Files are copied with the permissions they have on the host. Downloaded files (the event images) are
# often 600 = owner-only, which nginx's worker user can't read -> 403. Make everything world-readable
# (X = execute only on directories, so they stay traversable).
RUN npm run build && chmod -R a+rX dist/frontend/browser

# ---- runtime stage: only nginx + the built files ----
FROM nginx:stable-alpine
# replaces the image's default server config
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist/frontend/browser /usr/share/nginx/html
EXPOSE 80
