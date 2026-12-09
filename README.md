<div align="center">
  <img src="https://raw.githubusercontent.com/engolearn-platform/.github/main/profile/assets/engolearn-mark.png" alt="EngoLearn brand mark" width="88" />
  <h1>EngoLearn Backend</h1>
  <p><strong>The application backend for an AI-powered English learning platform.</strong></p>
  <p>
    <a href="https://github.com/engolearn-platform/engolearn-backend/actions/workflows/ci.yml"><img alt="CI workflow status (main)" src="https://github.com/engolearn-platform/engolearn-backend/actions/workflows/ci.yml/badge.svg?branch=main" /></a>
    <img alt="Java 21" src="https://img.shields.io/badge/Java-21-ED8B00?style=flat-square" />
    <img alt="Spring Boot 4.1" src="https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F?style=flat-square" />
    <img alt="MongoDB" src="https://img.shields.io/badge/MongoDB-Replica%20Set-47A248?style=flat-square" />
    <img alt="Docker Compose" src="https://img.shields.io/badge/Docker-Compose-2496ED?style=flat-square" />
  </p>
  <p>
    <a href="https://engolearn.vercel.app/"><strong>Live demo</strong></a> &nbsp;·&nbsp;
    <a href="https://github.com/engolearn-platform/engolearn-frontend">Frontend</a> &nbsp;·&nbsp;
    <a href="https://github.com/engolearn-platform">Organization</a>
  </p>
</div>

---

## Overview

EngoLearn Backend powers a CEFR-aligned learning experience covering topic and grammar lessons, personalized learning paths, proficiency assessment, AI-assisted speaking practice, and an AI companion. It also supports content management, subscriptions, payment integration, and usage-based entitlements.

The backend is a single Spring Boot application built around explicit business domains. Its design prioritizes clear module boundaries, transactional consistency, protected learner data, and integration with external AI and media services.

**Quick navigation:** [Architecture](#architecture) · [Business modules](#business-modules) · [Engineering highlights](#engineering-highlights) · [Getting started](#getting-started) · [API documentation](#api-documentation) · [Testing](#testing--code-quality) · [Deployment](#deployment) · [Documentation](#documentation)

## Architecture

The application follows a **feature-oriented modular monolith**. Each business module owns its behavior and persistence; cross-module collaboration uses explicit contracts rather than direct access to another module’s internal repositories.

```mermaid
flowchart TB
    Client["Web application"]
    subgraph Backend["Spring Boot · Modular monolith"]
        direction TB
        Entry["REST controllers · SSE controllers · WebSocket handlers"]
        Security["Authentication & authorization"]
        subgraph Domains["Business modules"]
            direction LR
            Learning["Topic · Grammar · Learning Path"]
            Assess["Placement · Assessment"]
            AI["Companion · Speaking"]
            Commerce["Subscription · Payment · Quota"]
            Support["User · Media · Management · Micro-skills"]
        end
        Entry --> Security --> Domains
    end
    Client -->|"REST / SSE / WebSocket"| Entry
    Domains --> Mongo["MongoDB · Application data"]
    AI --> Qdrant["Qdrant · Vector memory index"]
    AI --> Models["Gemini · Speech providers"]
    Commerce --> Payment["VNPay"]
    Support --> Media["Cloudinary"]
```

The diagram groups responsibilities for readability; these groups are not separately deployed services or a complete module-dependency graph.

**Design principles**

- Feature-first packages under `fit.iuh.engolearn`, with business interfaces and feature-owned implementations.
- Explicit public contracts for cross-feature collaboration; no direct cross-feature collection access.
- Transaction boundaries around consistent state changes; external provider calls stay outside database transactions.
- Shared infrastructure remains domain-neutral. ArchUnit tests enforce selected architectural rules.

See the [system overview](docs/architecture/system-overview.md), [package structure](docs/architecture/package-structure.md), and [cross-feature communication policy](docs/architecture/cross-feature-communication.md).

## Business modules

| Domain | Responsibilities |
| --- | --- |
| Learning | Topic lessons, vocabulary and quizzes; grammar roadmap and practice; learning paths and daily activities. |
| Assessment | Placement tests, periodic proficiency assessments, grading and result review. |
| AI | Context-aware companion conversations, long-term memory, real-time speaking sessions and speech assessment. |
| Commerce | Subscription plans and trial benefits, payment lifecycle, entitlement policies and usage accounting. |
| Platform | Authentication, profiles, RBAC, media management, micro-skill catalog and management dashboard. |

See the [module map](docs/architecture/module-map.md) for package-level ownership and dependencies.

## Engineering highlights

| Capability | Implementation |
| --- | --- |
| **AI companion** | Builds request-scoped context, resolves supported screen context, calls authorized learning tools, and streams responses through SSE. [Companion architecture](docs/technical/ai-companion/README.md) |
| **Semantic memory** | MongoDB stores canonical learner memories; Qdrant serves as a derived semantic retrieval index, with reconciliation and recovery support. [Memory recovery](docs/technical/ai-companion/recovery.md) |
| **Real-time speaking** | Ticket-based WebSocket sessions integrate speech recognition, Gemini conversation generation, speech synthesis, and pronunciation assessment. [Speaking architecture](docs/technical/speaking-ai/README.md) |
| **Transactional delivery** | MongoDB transactions, durable outbox delivery, consumer receipts and idempotent processing coordinate subscription, payment and quota state. [Delivery ADR](docs/architecture/decisions/ADR-0002-durable-subscription-payment-quota-delivery.md) |
| **Subscription & quota** | Versioned policies, period-specific entitlements, usage ledgers and quota windows control access to metered capabilities. [Subscription architecture](docs/technical/subscription/README.md) |
| **Security** | JWT sessions using HttpOnly cookies, server-side role authorization, and ownership validation for protected resources. [Security policy](docs/architecture/security-authorization.md) |

## Technology stack

| Area | Technology |
| --- | --- |
| Runtime & framework | Java 21, Spring Boot 4.1.1, Maven |
| HTTP & security | Spring MVC, Spring Security, JWT, OpenAPI / Swagger UI |
| Data & memory | Spring Data MongoDB, MongoDB replica set, Qdrant |
| AI & speech | Google GenAI SDK, Spring AI, Gemini, AssemblyAI, Cartesia, Azure Speech |
| Real-time transport | Server-Sent Events (SSE), WebSocket |
| External integrations | Cloudinary, VNPay |
| Testing & quality | JUnit, Testcontainers, ArchUnit, Spotless, JaCoCo, SonarCloud |
| Infrastructure & delivery | Docker Compose, GitHub Actions, Render, MongoDB Atlas, Qdrant Cloud |

## Getting started

### Prerequisites

- Git, JDK 21, Docker with Compose v2.
- PowerShell for the repository’s sample-data importer.
- Provider credentials only for the external capabilities you intend to use.

The Maven Wrapper is included; a global Maven installation is not required. The commands below run from the repository root.

### 1. Clone and configure

```bash
git clone https://github.com/engolearn-platform/engolearn-backend.git
cd engolearn-backend
```

Create a local `.env` from [`.env.example`](.env.example).

```powershell
Copy-Item .env.example .env
```

On Linux or macOS, use `cp .env.example .env`.

- Keep `MONGODB_URI` and `APP_DB` aligned with the local Compose replica set and its advertised port `27017`.
- Replace the example `AUTH_JWT_SECRET` with a private random signing key of at least 32 bytes.
- Set `CORS_ALLOWED_ORIGINS` to the frontend origin (normally `http://localhost:3000`).
- Configure `AI_COMPANION_GEMINI_API_KEY` for AI Companion; Speaking uses separate provider settings, including `GEMINI_API_KEY`.

Never commit populated environment files or use production credentials in local development. See the [runtime configuration contract](docs/architecture/runtime-configuration.md) for the full setup.

### 2. Start local infrastructure

```bash
docker compose up -d
docker compose ps
```

Wait for MongoDB to become healthy before starting the application. The [Compose configuration](docker-compose.yaml) runs the supporting services; the Java application runs separately.

| Service | Local address |
| --- | --- |
| MongoDB replica set | `localhost:27017` |
| Mongo Express | [localhost:8081](http://localhost:8081) (credentials in local `.env`) |
| Qdrant REST | [localhost:6333/readyz](http://localhost:6333/readyz) |

Use `docker compose logs -f mongodb` for database diagnostics and `docker compose down` to stop the services without removing volumes. The `-v` option deletes persistent volumes.

### 3. Import sample data

Import the bundled datasets into a disposable local development database. The sample data provides content and policies needed to exercise the learning and subscription features.

```powershell
Copy-Item .\tools\mongo-json-importer\.env.example .\tools\mongo-json-importer\.env
.\tools\mongo-json-importer\import.ps1 -DryRun
.\tools\mongo-json-importer\import.ps1
```

Create the importer configuration only if it does not already exist. Keep `MONGO_IMPORT_OBJECT_ID_FIELDS=none` to preserve sample ID types. Review the dry run and confirm the local target before typing `IMPORT`. The default `skip` conflict policy preserves existing records; legacy alternatives marked explicit-only are excluded from automatic discovery.

See the [importer guide](tools/mongo-json-importer/README.md) for individual datasets and troubleshooting.

### 4. Run the backend

**Windows PowerShell**

```powershell
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

**Linux / macOS**

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

The API is available at `http://localhost:8080`. Check [health](http://localhost:8080/actuator/health) and open [Swagger UI](http://localhost:8080/swagger-ui/index.html). To run the full web application, follow the [frontend setup](https://github.com/engolearn-platform/engolearn-frontend).

## API documentation

| Endpoint | Purpose |
| --- | --- |
| [`GET /swagger-ui/index.html`](http://localhost:8080/swagger-ui/index.html) | Interactive API reference (dev only) |
| [`GET /v3/api-docs`](http://localhost:8080/v3/api-docs) | OpenAPI JSON; grouped documents at `/v3/api-docs/{group}` (dev only) |
| `POST /api/v1/auth/login` | Sign in and establish a cookie-based session |
| [`GET /actuator/health`](http://localhost:8080/actuator/health) | Application health |
| [`GET /actuator/health/readiness`](http://localhost:8080/actuator/health/readiness) | Readiness probe |

For protected Swagger requests, sign in through the **User** group. The browser retains the HttpOnly `ACCESS_TOKEN` cookie for subsequent same-origin requests. Standard REST success responses use `ApiResponse<T>` and errors use `ProblemDetail`; provider callbacks and streaming protocols have their own wire contracts.

For real-time protocols, see [Companion HTTP/SSE](docs/technical/ai-companion/api-contract.md) and [Speaking REST/WebSocket](docs/technical/speaking-ai/api-contract.md).

## Testing & code quality

```bash
./mvnw spotless:check
./mvnw test
./mvnw clean verify
```

On Windows, use `.\mvnw.cmd` with the same Maven goals. Follow the [CI verification guide](docs/runbooks/ci-verification.md) to configure isolated test inputs and Docker before running integration suites.

- Unit and integration tests cover business behavior and persistence; Testcontainers provides disposable MongoDB replica-set databases for supported suites.
- ArchUnit checks selected module-boundary rules; Spotless uses Palantir Java Format.
- GitHub Actions runs Maven verification and publishes JaCoCo/test reports, with SonarCloud analysis for eligible runs. Docs-only changes bypass backend verification.

Inspect test reports for conditional skips and unmet prerequisites. Passing automated tests does not establish live provider availability or full end-to-end acceptance.

## Deployment

| Spring profile | Environment |
| --- | --- |
| `dev` | Local infrastructure, HTTP development cookies, Swagger enabled |
| `prod` | Managed MongoDB replica set, deployment environment variables, HTTPS cookies, Swagger disabled |

Select exactly one runtime profile. The hosted backend uses Render, MongoDB Atlas and Qdrant Cloud; the frontend is deployed separately on Vercel.

To build and run a production artifact:

```bash
./mvnw -DskipTests package
java -jar target/engolearn-0.0.1-SNAPSHOT.jar --spring.profiles.active=prod
```

On Windows, replace `./mvnw` with `.\mvnw.cmd`. Supply the required production environment variables securely before startup, including the managed MongoDB URI, application database, JWT signing key, frontend CORS origins, and enabled integration credentials. Use `QDRANT_CLUSTER_ENDPOINT` and `QDRANT_KEY` for Qdrant Cloud. The production profile reads the HTTP port from `PORT`.

References: [runtime configuration](docs/architecture/runtime-configuration.md) · [Dockerfile](Dockerfile) · [deployment health checks](docs/deployment/health-smoke-check.md).

## Documentation

| Area | Reference |
| --- | --- |
| Documentation index | [Backend documentation](docs/README.md) |
| Architecture | [System overview](docs/architecture/system-overview.md) · [Module map](docs/architecture/module-map.md) · [Package structure](docs/architecture/package-structure.md) |
| Technical contracts | [Module technical documentation](docs/technical/README.md) |
| Runtime & operations | [Runtime configuration](docs/architecture/runtime-configuration.md) · [VNPay runbook](docs/runbooks/vnpay.md) · [Vector recovery](docs/technical/ai-companion/recovery.md) |
| Development | [Implementation conventions](docs/architecture/implementation-conventions.md) · [CI verification](docs/runbooks/ci-verification.md) |

The README provides a starting point. Feature-specific contracts and architecture documentation remain authoritative for implementation details.
