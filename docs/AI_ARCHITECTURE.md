# AI Architecture

The AI layer helps people read the market data faster. It never approves, changes or deletes records, and every output is either clearly labelled as data or as interpretation that a person must review.

## Components

| Component | File | Role |
|---|---|---|
| AI gateway | `ai/AiGateway.java` | Picks the configured provider and decides the mode: LIVE or DEMO. |
| Providers | `ai/AnthropicProvider.java`, `ai/OpenAiProvider.java`, `ai/AzureOpenAiProvider.java` (`OpenAiCompatibleProvider` base) | One `complete(system, user, maxTokens)` call each. |
| Assistant | `ai/AssistantService.java` | Answers questions: intent, entity extraction, data retrieval, narrative, recommendations, logging. |
| Insights | `ai/InsightService.java` | Generates reviewable insights after each publication. |
| Configuration | `ai/AiProperties.java`, `application.yml` (`app.ai.*`), setting `ai.external.data.sharing` | Provider, model, keys (environment only), timeout. |

## Modes

| Mode | When | What happens |
|---|---|---|
| **DEMO** (default) | No API key for the selected provider, **or** the administrator setting `ai.external.data.sharing` is off (default off), **or** the provider call fails | A rule-based summary is built from the same retrieved facts. The interpretation starts with "[Demonstration mode: rule-based summary, no language model was called]". The UI shows a "Demonstration mode" badge and banner. No data leaves the server. |
| **LIVE** | Key present **and** external sharing switched on by an administrator | The question and the retrieved aggregated facts (not raw rows) are sent to the provider with the system prompt below. The answer is shown as "Interpretation" next to the untouched data table. |

The status (`GET /api/v1/ai/status`) explains which condition applies; Settings shows it to administrators. Keys are never stored in the database or shown in the UI.

### Providers

| `AI_PROVIDER` | Variables | Default model |
|---|---|---|
| `anthropic` (default) | `ANTHROPIC_API_KEY`, optional `ANTHROPIC_MODEL` | `claude-opus-5-5` via the official `anthropic-java` SDK, effort `medium`, 2 retries, 60 s timeout. **Server-side refusal fallbacks are enabled** (`fallbacks: "default"` with the `server-side-fallback-2026-07-01` beta), so if the primary model declines a request the API may answer with a fallback model; the model that answered is logged per interaction. If the request is still declined, the interpretation says the provider declined to answer; the data table and sources are still shown. |
| `openai` | `OPENAI_API_KEY`, `OPENAI_MODEL`, optional `OPENAI_BASE_URL` | Chat Completions over HTTPS. |
| `azure-openai` | `AZURE_OPENAI_API_KEY`, `AZURE_OPENAI_ENDPOINT`, `AZURE_OPENAI_DEPLOYMENT`, `AZURE_OPENAI_API_VERSION` | Chat Completions on the client's Azure deployment (keeps data in the client's tenant). |

## Assistant pipeline

1. **Guard**: questions asking to approve, change, delete or publish anything are classified `ACTION_REQUEST` and answered with an explanation of the approval workflow. No tool can write data.
2. **Intent** (keyword rules): OVERVIEW, FAMILY, COMPETITOR, CHANNEL, RISK, OPPORTUNITY, FORECAST, ANOMALY, DATA_QUALITY.
3. **Entities**: MAT year, product family and corporation names matched against master data (longest match wins); the screen's filters are merged in.
4. **Retrieval**: the same analytics services that feed the dashboards, run **as the signed-in user**, so row-level data scope applies (a viewer restricted to ACARBOSE only ever sees ACARBOSE figures, also through the AI).
5. **Facts and sources**: each figure is a `Fact(metric, value, source)`; each source has an id (S1, S2…), a title, a description and the screen route where the figure can be checked.
6. **Interpretation**: rule-based narrative (DEMO) or the language model's answer (LIVE).
7. **Recommendations**: at most three, always labelled "needs human review".
8. **Logging**: every question, mode, provider, model, latency and the facts used are stored in `ai_interaction` (visible to the user under "Your recent questions"; auditable by governance).

### System prompt (LIVE)

The model is told to answer only from the supplied data, cite the source id after each figure, say what is missing rather than guess, avoid medical, legal or investment advice, state that it cannot change records, and end with at most three "Suggested:" steps that a person must review.

## Insights

Generated after each dataset is published (and at start-up if none exist), asynchronously:

| Type | Rule |
|---|---|
| SUMMARY | Market and Strides MAT change, share and rank |
| OBSERVATION | 4-4-5 calendar effect detected in monthly data |
| RISK (HIGH/MEDIUM) | Strides sales decline, share loss or price erosion above thresholds in a family |
| ACTION | Top-5 opportunity families (35% market size, 25% growth, 25% share headroom, 15% client momentum) |
| TREND | Fastest-growing families |
| ANOMALY | Month values more than the configured z-score from a week-adjusted trend |
| NEXT_STEP | Data quality follow-ups |

Every insight starts as PENDING_REVIEW. An analyst or administrator accepts it, or dismisses it with a reason; the decision is kept in history. Users with a data scope only see insights for families in their scope.

## Forecasting and anomaly detection

Statistical, not generative: least-squares linear trend over the last 12 monthly values with a week adjustment for 5-week months (4-4-5 calendar), 95% prediction band, R² reported; anomalies are residuals beyond the configured z-score with a minimum sales threshold (`analytics.anomaly.*` settings). These are labelled as signals for review.

## Safeguards summary

| Risk | Control |
|---|---|
| Confidential data sent externally without approval | DEMO by default; LIVE needs a key **and** an explicit administrator setting; only aggregated facts are sent; Azure option keeps data in the client tenant. |
| Hallucinated figures | Data shown separately from interpretation; every figure has a source; prompt forbids invented numbers. |
| AI acting on records | No write paths from AI code; action requests refused; insights and recommendations need human review. |
| Over-reach of permissions | Retrieval runs with the user's roles and data scope. |
| Traceability | `ai_interaction` and `ai_insight` tables, review history, audit log. |

## Proposed enhancements (not built)

- Retrieval over documents (labels, tenders, price lists) with the same source-citation rules.
- Model evaluation set built from reviewed insights before enabling LIVE mode in production.
- Per-role limits on AI usage and cost reporting.
