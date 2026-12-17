# Strides Market Intelligence

Market intelligence platform for **Strides Pharma** built by Technoboost on the starter pack below: validated IQVIA Excel imports, maker-checker governance, executive dashboards, reports and a source-citing AI assistant.

- Documentation: [docs/README.md](docs/README.md)
- Run locally: [docs/DEPLOYMENT_GUIDE.md](docs/DEPLOYMENT_GUIDE.md)
- What is done and what is open: [docs/IMPLEMENTATION_STATUS.md](docs/IMPLEMENTATION_STATUS.md)

---

# StarterProject

Full-stack starter: Spring Boot 4.1 / Java 25 API (`backend/`) + Vite / React 19 client (`frontend/`).

```bash
# 1. database
cd backend && docker compose up -d

# 2. API on :8080
./mvnw spring-boot:run

# 3. UI on :5173
cd ../frontend && npm install && npm run dev
```

Dev admin login: `admin@technoboost.com` / `Admin@123`. See `backend/README.md` and `frontend/README.md` for details.
