# User Guide

Strides Market Intelligence turns the monthly IQVIA US generics extract into dashboards, reports and reviewed insights. This guide follows the sidebar.

## Signing in

Open the application (locally http://localhost:5173) and sign in with your e-mail and password. "Request access" creates an inactive account that an administrator must activate.

**Local demo accounts** (development build only, created by the dev seed; never use them in a shared environment):

| Role | E-mail | Password |
|---|---|---|
| Administrator | admin@technoboost.com | Admin@123 |
| Executive | executive@technoboost.com | Demo@1234 |
| Market analyst | analyst@technoboost.com | Demo@1234 |
| Data steward | steward@technoboost.com | Demo@1234 |
| Approver (QA) | approver@technoboost.com | Demo@1234 |
| Viewer | viewer@technoboost.com | Demo@1234 |

## Everywhere

- **Sidebar** shows only what your role can use; ☰ collapses it (on small screens it slides in).
- **Breadcrumbs** at the top show where you are; click any level to go back.
- **Global search** (Ctrl+K): families, corporations, molecules, NDCs and screens. Arrow keys and Enter to open.
- **☾ / ☀** switches light and dark mode (remembered on this browser).
- **🔔** notifications: submissions, decisions, publications and insights for your role.
- **Filters** (MAT period, family, super channel, channel, dosage form, brand/generic) are shared by the analytics screens, the AI assistant and reports. "Clear filters" resets them.
- **Chart / Table** switch on every chart shows the exact figures. Hover a chart for values; click bars to drill down or filter.
- **Tables**: search box, click a column header to sort, rows per page and paging at the bottom, click a row for details.
- **Export Excel** buttons download what you see (with an "About" sheet naming the source file and its checksum).

## Insight

**Executive dashboard** — KPI cards (market sales, Strides sales, value share, rank, families led, price per unit), AI insights waiting for review, sales and share by MAT year, the last 12 months (note the 4-4-5 calendar: Jun, Sep, Dec and Mar have five weeks), top families, leading corporations, super channels, brand vs generic and record lifecycle.

**Product portfolio** — one row per Strides product family: market size and growth, Strides sales and share, share change, rank, leader, competitors, price change, 12-month sparkline, opportunity score and position (leader, challenger, follower, not present, exited). Click a family for its detail page: KPIs, MAT trend, Strides forecast with range, competitors, channels, lifecycle and top SKUs; "Ask AI" opens the assistant on that family.

**Competitors** — corporations ranked by sales, biggest share movers, and a table including overlap with Strides families. Click for a corporation's trend, families (head-to-head with Strides) and channels.

**Channels** — market and Strides share by super channel and channel, by year and month. Click a channel to filter the other screens.

**Market intelligence** — six-month forecast with a 95% range (Strides or market), risk signals (declines, share loss, price erosion) and monthly anomalies. These are statistical prompts for review, not conclusions.

**AI assistant** — ask questions in plain English. Each answer shows:
1. the mode badge: **Demonstration mode** (rule-based, no language model, no data leaves the server) or **Live AI**;
2. **Interpretation**;
3. **Data from the published dataset** with a source tag per figure;
4. **Sources**, each linking to the screen where you can check the figure;
5. **Suggested next steps**, marked *needs human review*.

The assistant only reads data you are allowed to see and cannot approve or change anything.

**AI insights** — generated after each publication. Analysts accept or dismiss them (dismissing needs a reason). Only accepted insights should be used in decisions.

## Data

**Record explorer** (analyst, steward, approver, admin) — every row of the extract (family, NDC, pack, channel) with filters for lifecycle, data-quality flag and "Strides only". Click a row for all attributes, annual and monthly values and validation notes, traced to the worksheet row.

**Master data** — families, molecules, salts, dosage forms, channels, corporations, manufacturers, product groups, products and SKUs. Click a record for details, usage and change history.
- Data stewards: **+ New**, **Edit** or **Delete** opens a form; enter a justification and **Submit for approval**. Nothing changes until an approver signs. Records used by published data cannot be deleted (deactivate instead).
- **Bulk upload**: export the list, edit it in Excel (keep ID and Version for changes, leave ID blank for new rows), upload, check the validation preview, then submit the whole file as one approval.

**Excel imports** (steward, approver, admin) — drag a new IQVIA workbook onto the upload area. Validation runs automatically; open the batch to see rows loaded, rejected and flagged, the data quality score, the reconciliation table (workbook totals vs database totals per period) and the issue list. When it looks right, **Submit for approval**. After an approver signs, the batch is published and every screen switches to it.

**Data quality** — score, issues by rule with their meaning, completeness and duplicates for the published dataset.

**Reports** — pick a report on the left, preview it with the current filters, export to Excel or print. Governance reports (data quality, change history) are limited to approvers and administrators.

## Governance

**Approvals** — the maker-checker queue.
- Approvers open a request, review the field-by-field change and justification, then **Approve…** or **Reject…**. Both require your password (electronic signature); rejection requires a reason. You cannot decide your own requests.
- Other users see their own requests here and can **Withdraw** a pending one.

**Audit trail** (approver, admin) — record history (who changed what, when and why, with before/after values) and, for administrators, the API access log.

**Users & access** (admin) — create users, activate or deactivate, change roles (with a reason) and set a data scope that limits a user to chosen product families.

**Settings** (admin) — AI provider status and external data sharing, analytics thresholds, client corporation name and import limits. Every change is logged.

## Monthly refresh in five steps

1. Steward uploads the new IQVIA workbook (Excel imports).
2. Steward reviews rejected rows, warnings and reconciliation; fixes master data via approvals if needed.
3. Steward submits the batch with a justification.
4. Approver reviews and signs; the dataset is published and insights are regenerated.
5. Analyst reviews the new insights; executives use the dashboard and reports.
