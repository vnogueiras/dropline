# Dropline – local commands (P1-18). `make` or `make help` lists them.
# Everything runs in Docker: building and running the app needs neither Java nor Node on your machine.

# Compose project "infra" = the name Compose already derives from the infra/ folder, made explicit so the
# volume names below are predictable (infra_postgres_data, ...).
PROJECT := infra
COMPOSE := docker compose -p $(PROJECT) -f infra/docker-compose.yml --env-file .env
BACKEND_IMAGE := dropline/catalog-service

# JDK 25 container that runs the Maven build; ~/.m2 lives in a named volume so dependencies download once
JDK_IMAGE := eclipse-temurin:25-jdk
MAVEN_IN_DOCKER := docker run --rm -v "$(CURDIR)/backend:/build" -v dropline-m2:/root/.m2 -w /build $(JDK_IMAGE)

.DEFAULT_GOAL := help
.PHONY: help env infra app image image-backend image-frontend stop-app down ps logs reset-db

help: ## List the commands
	@grep -E '^[a-z-]+:.*## ' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*## "}; {printf "  \033[36mmake %-15s\033[0m %s\n", $$1, $$2}'

env: ## Create .env from .env.example (first run only; never overwrites)
	@test -f .env && echo ".env already exists" || (cp .env.example .env && echo "created .env from .env.example")

infra: env ## Start the infrastructure only (Postgres, Redis, Kafka, UIs, Prometheus, Grafana) – run the app from your IDE
	$(COMPOSE) up -d

app: env ## Start everything: infra + catalog-service + frontend → http://localhost:4200
	@docker image inspect $(BACKEND_IMAGE) >/dev/null 2>&1 || $(MAKE) image-backend
	$(COMPOSE) --profile app up -d --build

image: image-backend image-frontend ## Build both application images

# Jib's buildTar needs no Docker daemon inside the build container: it writes the image as a tar, then we load it.
# The arm64 Maven profile activates by itself inside the container on Apple Silicon (os.arch = aarch64).
image-backend: ## Build the catalog-service image with Jib, inside a JDK 25 container
	$(MAVEN_IN_DOCKER) ./mvnw -B -ntp -pl catalog-service -am package -DskipTests jib:buildTar
	docker load -i backend/catalog-service/target/jib-image.tar

image-frontend: env ## Build the frontend image (multi-stage Dockerfile)
	$(COMPOSE) --profile app build frontend

stop-app: ## Stop catalog-service + frontend, keep the infra running (back to the IDE)
	$(COMPOSE) --profile app stop catalog-service frontend

down: ## Stop and remove all containers (data volumes are kept)
	$(COMPOSE) --profile app down

ps: ## Show the containers and their health
	$(COMPOSE) --profile app ps

logs: ## Follow logs: make logs [s=catalog-service]
	$(COMPOSE) --profile app logs -f --tail 100 $(s)

# Redis is reset too: after a new database, cached events would point at rows that no longer exist.
reset-db: ## Delete the Postgres + Redis data; the next app start migrates and seeds again
	$(COMPOSE) --profile app rm -s -f catalog-service postgres redis
	docker volume rm -f $(PROJECT)_postgres_data $(PROJECT)_redis_data
	$(COMPOSE) up -d postgres redis
	@echo "Database reset. Run 'make app' (or start the app from your IDE) to migrate and seed."
