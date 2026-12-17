# Strides Market Intelligence — Documentation

Client: **Strides Pharma** · Implementation partner: **Technoboost** · Source data: `IQVIA_MAT Mar26.xlsx` (IQVIA US generics, MAT Mar 2021 – Mar 2026 and 12 monthly periods).

A web application that imports the IQVIA extract with validation and reconciliation, governs reference data through maker-checker approvals, and gives executives and analysts dashboards, reports and an AI assistant that cites its sources and never changes records.

## Quick start (this PC)

See [DEPLOYMENT_GUIDE.md](DEPLOYMENT_GUIDE.md) §1. Then open http://localhost:5173 and sign in (demo accounts in [USER_GUIDE.md](USER_GUIDE.md)).

## Documents

| Document | Contents |
|---|---|
| [BUSINESS_REQUIREMENTS.md](BUSINESS_REQUIREMENTS.md) | Objectives, scope, roles, processes, KPIs, rules; confirmed [C] vs proposed [P] |
| [FUNCTIONAL_REQUIREMENTS.md](FUNCTIONAL_REQUIREMENTS.md) | Functional and non-functional requirements by module |
| [MODULES_AND_FEATURES.md](MODULES_AND_FEATURES.md) | Module catalogue and screens |
| [DATA_DICTIONARY.md](DATA_DICTIONARY.md) | Every workbook column and derived measure |
| [EXCEL_MAPPING.md](EXCEL_MAPPING.md) | Column-to-table mapping, validation rules, reconciliation baseline |
| [DATABASE_DESIGN.md](DATABASE_DESIGN.md) | Normalised schema, keys, indexes, migrations |
| [SYSTEM_ARCHITECTURE.md](SYSTEM_ARCHITECTURE.md) | Components, flows, design decisions |
| [API_DOCUMENTATION.md](API_DOCUMENTATION.md) | REST endpoints and conventions |
| [AI_ARCHITECTURE.md](AI_ARCHITECTURE.md) | Providers, demo/live modes, safeguards, insights |
| [SECURITY_AND_COMPLIANCE.md](SECURITY_AND_COMPLIANCE.md) | Controls and gaps (considerations only, no compliance claim) |
| [TESTING_REPORT.md](TESTING_REPORT.md) | Import reconciliation, API and browser tests |
| [DEPLOYMENT_GUIDE.md](DEPLOYMENT_GUIDE.md) | Local run, configuration, production deployment |
| [USER_GUIDE.md](USER_GUIDE.md) | How to use each screen; monthly refresh procedure |
| [IMPLEMENTATION_STATUS.md](IMPLEMENTATION_STATUS.md) | Checklist, decisions, open questions, next steps |

## Repository layout

```
backend/    Spring Boot API (Java 25), Flyway migrations in src/main/resources/db/migration
frontend/   React 19 + Vite client
docs/       this documentation
tests/api/  end-to-end API test scripts (Python, run against a started backend)
```
