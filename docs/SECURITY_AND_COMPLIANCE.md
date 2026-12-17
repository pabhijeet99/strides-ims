# Security and Compliance Considerations

> **No compliance claim.** This application has **not** been validated or formally assessed against 21 CFR Part 11, EU GMP Annex 11, GAMP 5, HIPAA, GDPR, SOC 2 or any other regulation or standard. The controls below are design considerations that can support a future assessment. Validation (URS, risk assessment, IQ/OQ/PQ, traceability matrix, supplier assessment, SOPs and training) is the client's decision and responsibility and has not been performed.

## Data classification

The IQVIA extract is licensed, commercially confidential third-party data about Strides' and competitors' sales. It contains no patient or personal health information. User accounts contain names and e-mail addresses (personal data).

## Implemented controls

### Identity and access

| Control | Implementation |
|---|---|
| Authentication | E-mail + password, BCrypt (cost 12); JWT access token 15 min, rotating refresh token 7 days (starter pack) |
| Password strength | Validator: 8+ characters with upper, lower, digit and symbol |
| Brute-force protection | Auth endpoints limited to 20 requests per minute per client (HTTP 429) |
| Self-registration | New self-registered accounts are **inactive** until an administrator activates them (changed from the starter, which activated immediately) |
| Role-based access | Six roles (Viewer, Executive, Market analyst, Data steward, Approver, Administrator) enforced on every endpoint with `@PreAuthorize`; the UI hides what a role cannot use, but the server is the authority |
| Row-level data scope | Administrators can restrict a user to selected product families; applied to analytics, record explorer, reports, insights and the AI assistant |
| Least privilege for admins | An administrator cannot change their own role or deactivate their own account |

### Integrity and traceability

| Control | Implementation |
|---|---|
| Maker-checker | Imports and every master data create, change, delete or bulk change are requests; nothing is applied until an approver decides |
| Segregation of duties | The requester cannot approve their own request (server-enforced, HTTP 403) |
| Electronic signature (design consideration) | Approve or reject requires password re-entry; the signer, date/time and meaning ("Approved" / "Rejected") are stored with the request; rejection requires a reason |
| Record history | `sys_record_history`: who, when, action, before and after values, reason. Append-only from the application (no update or delete API) |
| API access log | Every API call: user, method, URI, status, duration, IP (`audit_logs`) |
| Optimistic locking | Version numbers on master records; a stale edit returns 409 instead of overwriting |
| Soft delete | Master records are deactivated or soft-deleted, never physically removed, so published data stays traceable |
| Source file integrity | Uploaded workbooks are stored unchanged, set read-only, and fingerprinted with SHA-256; reports carry the checksum of the source |
| Reconciliation | Each import compares workbook totals with database totals per MAT year and month before publication |
| Original workbook | The client workbook is only read; the application never writes to it |

### Data protection

| Control | Implementation |
|---|---|
| Secrets | JWT secret, database credentials and AI keys are read from environment variables. The production profile has no default JWT secret and fails to start without one. |
| Client data and external AI | AI runs in DEMO mode by default; LIVE mode needs both a provider key and the administrator setting `ai.external.data.sharing=true`. Only aggregated facts are sent, never the workbook or raw rows |
| Excel exports | Formula-injection guard (cells starting with `= + - @` are written as text); each export is logged |
| Uploads | `.xlsx` only, 50 MB limit, streaming parser (no macros executed, no formulas evaluated) |
| Logging | SQL parameter logging is off (it exposed password hashes in the starter's dev logging); errors return generic messages without stack traces |
| CORS | Only origins listed in `CORS_ALLOWED_ORIGINS` (default `http://localhost:5173`) may call the API from a browser; the starter allowed any origin with credentials |
| Repository hygiene | `.gitignore` excludes `backend/data/` and `*.xlsx` so client data is not committed |
| Transport | HTTPS must be terminated at the reverse proxy in any shared environment (not applicable to localhost) |

## Known gaps and recommendations

| Gap | Recommendation |
|---|---|
| Single-factor login | Add SSO (Azure AD / Entra ID via OIDC) with MFA |
| Database encryption at rest | Use a managed PostgreSQL with encryption and automated, tested backups |
| Audit log immutability at the database level | Restrict the application database user to INSERT on audit tables, ship logs to a WORM store or SIEM |
| Electronic signature policy | If Part 11 / Annex 11 alignment is required: signature manifestation on printouts, session re-authentication rules, periodic access reviews, documented SOPs |
| Session handling | Refresh tokens are stored client-side by the starter; consider httpOnly cookies and a shorter refresh lifetime |
| Dependency and container scanning | Add OWASP dependency-check / npm audit to CI |
| Penetration test | Before production use |
| Data retention | Define retention for imports, AI interactions and logs with the client |
| Local demo credentials | Demo accounts and passwords exist only in the dev profile seed; remove or change them before any shared deployment |
