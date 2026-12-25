# Deployment Guide

## 1. Local run on this PC (as set up)

Tools are portable and live on drive D (drive C is nearly full):

| Tool | Location |
|---|---|
| JDK 25 | `D:\Technoboost\tools\jdk-25.0.5.1+2` |
| PostgreSQL 17 | binaries `D:\Technoboost\tools\pgsql17`, data `D:\Technoboost\tools\pgdata` (user `postgres`, database `technoboost_dev`, localhost only) |
| Maven and npm caches | `D:\Technoboost\tools\m2`, `D:\Technoboost\tools\npm-cache` |
| Environment script | `D:\Technoboost\tools\env.sh` (Git Bash) sets JAVA_HOME, PATH, temp and cache folders |

Start, in Git Bash:

```bash
# 1. database (if not already running)
/d/Technoboost/tools/pgsql17/bin/pg_ctl -D /d/Technoboost/tools/pgdata -l /d/Technoboost/tools/pgdata.log start

# 2. API on http://localhost:8080 (Swagger UI: /swagger-ui.html)
source /d/Technoboost/tools/env.sh
cd "/d/Technoboost/Claude code/starter IMS v2/starter IMS v2/backend" && ./mvnw spring-boot:run

# 3. UI on http://localhost:5173 (new terminal)
source /d/Technoboost/tools/env.sh
cd "/d/Technoboost/Claude code/starter IMS v2/starter IMS v2/frontend" && npm install && npm run dev
```

On first start the dev profile runs the Flyway migrations, seeds the demo users and reference data, and imports `D:\Technoboost\Claude code\IQVIA_MAT Mar26.xlsx` once (read only; override with `IMPORT_BOOTSTRAP_FILE`). Uploaded files are kept in `backend/data/imports` (git-ignored).

Stop: Ctrl+C in each terminal; `pg_ctl -D /d/Technoboost/tools/pgdata stop` for the database.

On another machine with Docker, the starter's `backend/docker-compose.yml` can provide PostgreSQL instead (`docker compose up -d`).

## 2. Configuration

All secrets come from environment variables; nothing secret is committed.

| Variable | Required | Purpose |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | yes in production (`prod`) | `dev` seeds demo users and auto-imports the workbook; `prod` does neither |
| `JWT_SECRET` | yes in production | HMAC key (≥ 256 bits, hex). The prod profile has no default and will not start without it |
| `AWS_SECRET_NAME`, `AWS_REGION` | prod | One JSON secret in AWS Secrets Manager, loaded at startup by `SecretsManagerInitializer`. Required: `DATABASE_HOST`, `DATABASE_PORT`, `DATABASE_NAME`, `DATABASE_USER`, `DATABASE_PASSWORD` (or the RDS-managed `host`, `port`, `dbname`, `username`, `password`). Optional, used instead of env vars when present: `JWT_SECRET`, `CORS_ALLOWED_ORIGINS`, `IMPORT_STORAGE_DIR`, `AI_PROVIDER` and the AI keys. AWS credentials come from the instance/task role |
| `CORS_ALLOWED_ORIGINS` | yes when the UI is on another origin | Comma-separated list, e.g. `https://smi.strides.example` |
| `IMPORT_STORAGE_DIR` | recommended | Folder for uploaded workbooks (backed up, not web-served) |
| `AI_PROVIDER` | no | `anthropic` (default), `openai` or `azure-openai` |
| `ANTHROPIC_API_KEY`, `ANTHROPIC_MODEL` | for live AI with Anthropic | Default model `claude-opus-5-5` |
| `OPENAI_API_KEY`, `OPENAI_MODEL`, `OPENAI_BASE_URL` | for OpenAI | |
| `AZURE_OPENAI_API_KEY`, `AZURE_OPENAI_ENDPOINT`, `AZURE_OPENAI_DEPLOYMENT`, `AZURE_OPENAI_API_VERSION` | for Azure OpenAI | |
| `VITE_API_BASE_URL` | frontend build, if the API is not under `/api/v1` on the same host | |

### Turning on live AI

1. Obtain written approval from the client to send **aggregated** market figures to the chosen provider (or use Azure OpenAI in the client's own tenant).
2. Set the provider's key variables on the server and restart.
3. As administrator, open **Settings → AI → `ai.external.data.sharing`** and switch it on. The change is logged.
4. **Settings → AI provider** and the assistant badge should now show "Live".

Without both steps 2 and 3 the assistant stays in clearly labelled demonstration mode.

## 3. Production deployment (proposed)

```
Users ──HTTPS──► Reverse proxy / load balancer (TLS, HSTS)
                    ├── /            → static frontend (frontend/dist)
                    └── /api/        → Spring Boot (2+ instances, profile prod)
                                          └── PostgreSQL 17 (managed, encrypted, PITR backups)
                                          └── persistent volume for IMPORT_STORAGE_DIR
```

Build:

```bash
cd backend && ./mvnw -B clean package -DskipTests   # target/backend-*.jar (run tests in CI where Docker exists)
cd frontend && npm ci && npm run build               # frontend/dist
```

Run: `java -jar backend-*.jar` with the variables above (Java 25). Flyway migrates the schema on start (`ddl-auto: validate`). Swagger UI and API docs are disabled in prod.

First data load in production: sign in as a data steward, upload the workbook under **Excel imports**, review the validation and reconciliation, submit, and have an approver sign. There is no automatic import in prod.

Checklist before go-live:

- Remove or disable demo accounts (dev profile only, but verify), create named users, assign roles and data scopes
- Set `CORS_ALLOWED_ORIGINS`, TLS, and a strong `JWT_SECRET`
- Backups and restore test for the database and the import folder
- Log shipping for `audit_logs` and application logs
- Decide AI mode with the client (see above)
- Complete the items in SECURITY_AND_COMPLIANCE.md, "Known gaps"

## 4. Resetting the local database

`D:\Technoboost\tools\scripts\reset.py` drops and recreates `technoboost_dev`; the next backend start re-migrates, re-seeds and re-imports. This deletes all local changes, approvals and history.
