# MediNest AI proxy

A small Node.js server that sits between the MediNest app and OpenRouter. The OpenRouter API key lives
**only here**, in environment variables; it is never in the app, the APK, Gradle files or this repository.

## Endpoints (all require `Authorization: Bearer <client token>`)
| Method | Path | Purpose |
|---|---|---|
| GET | `/health` | Liveness (no auth) |
| GET | `/v1/config` | Default and fallback model ids (change via env, no app rebuild) |
| GET | `/v1/models` | Live model list from OpenRouter, filtered by `ALLOWED_MODELS` / `FREE_MODELS_ONLY` |
| POST | `/v1/chat` | `{model, messages}` → streamed OpenRouter response (SSE). Streaming, `max_tokens` cap and usage reporting are enforced server-side |

Behaviour:
- Per-token rate limiting (`429` + `Retry-After`).
- The upstream request is aborted when the app disconnects (user pressed Stop).
- Request and response bodies are never logged.
- The server refuses to start without a key and at least one client token.

## Run
```bash
cp .env.example .env        # fill in real values on the server only
set -a; . ./.env; set +a
npm start                   # or: docker build -t medinest-ai-proxy . && docker run --env-file .env -p 8787:8787 medinest-ai-proxy
npm test                    # unit tests (node --test)
```
Put it behind HTTPS (e.g. a reverse proxy with a TLS certificate); the app refuses plain HTTP.
Then in MediNest: **More → AI assistant settings** → proxy address, one client token, load models, enable.

No production URL or credentials are provided; each clinic deploys its own proxy.
