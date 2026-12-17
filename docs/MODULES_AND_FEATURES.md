# Modules and Features

| # | Module | Route | Source in workbook | Key features | Status flag |
|---|--------|-------|--------------------|--------------|-------------|
| 1 | Executive Dashboard | `/` | All measure columns | KPI cards with drill-down, MAT trend, monthly trend, top families, top competitors, channel mix, AI insights | [C] |
| 2 | Operational Dashboard | `/operations` | Import metadata, DQ rules | Dataset status, DQ score, pending approvals, anomalies, lifecycle counts | [P] |
| 3 | Portfolio (Product families) | `/portfolio`, `/portfolio/:id` | A, G, measures | Share, rank, growth, opportunity score, competitor ranking, channel/form split, SKUs, forecast | [C] + score [P] |
| 4 | Competitor Intelligence | `/competitors`, `/competitors/:id` | G, H, measures | Ranking, growth, overlap with Strides, head-to-head | [C] |
| 5 | Channel Analytics | `/channels` | E, F | Super channel → channel drill-down, Strides penetration | [C] |
| 6 | Market Explorer | `/explorer` | All columns | 27k-row grid, multi-filter, search, record detail with annual + monthly values and DQ flags, export | [C] |
| 7 | Reports | `/reports` | All | 6 standard reports with filters and Excel export | [C] |
| 8 | Data Import | `/imports`, `/imports/:id` | Whole workbook | Upload, validation, reconciliation, issue list, submit for approval, publish | [P] |
| 9 | Data Quality | `/data-quality` | DQ rules | Score, issues by rule, duplicates, missing values, lifecycle classification | [P] |
| 10 | Master Data | `/master-data/:type` | A–Q | CRUD for 7 entities, maker-checker, history, bulk export/upload | [P] |
| 11 | Approvals | `/approvals` | — | Inbox, proposed vs current diff, e-signature approve/reject | [P] |
| 12 | AI Assistant | `/assistant` + floating panel | All (read-only) | NL Q&A with sources, data vs interpretation, demo mode badge, report generation | [P] |
| 13 | AI Insights | `/insights` | All | Observations, trends, risks, actions, exec summary; human review | [P] |
| 14 | Notifications | `/notifications` + bell | — | Per user/role, unread count | [P] |
| 15 | Users & Roles | `/admin/users` | — | Roles, activation, data scopes (extends starter `UsersPage`) | Starter + [P] |
| 16 | Audit Trail | `/admin/audit` | — | Request log, record history, AI log | Starter + [P] |
| 17 | Settings | `/admin/settings` | — | Thresholds, client corporation, AI configuration status, external sharing | [P] |
| 18 | Authentication | `/login` | — | Starter JWT login/refresh, restyled | Starter |

Standard grid features in every list module: server pagination, sorting, quick search, column filters, Excel export, record details, status chips, history, role-based actions.
