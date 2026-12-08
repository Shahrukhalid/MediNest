'use strict';
// MediNest AI proxy: keeps the OpenRouter key on the server. Node.js 18+ (built-in fetch), no dependencies.
// Request and response bodies are never logged.

const http = require('http');
const { Readable, pipeline } = require('stream');
const { list, filterModels, buildUpstream, createRateLimiter, authorized, parseClients, createDailyQuota, auditLine } = require('./lib');
const fs = require('fs');

const config = {
  port: Number(process.env.PORT || 8787),
  openRouterKey: process.env.OPENROUTER_API_KEY || '',
  clients: parseClients(process.env.CLIENT_TOKENS),
  dailyLimit: Number(process.env.DAILY_REQUEST_LIMIT || 0),
  auditFile: process.env.AUDIT_LOG_FILE || '',
  allowedModels: list(process.env.ALLOWED_MODELS),
  defaultModel: process.env.DEFAULT_MODEL || '',
  fallbackModels: list(process.env.FALLBACK_MODELS),
  freeOnly: process.env.FREE_MODELS_ONLY === 'true',
  appUrl: process.env.APP_REFERER || 'https://medinest.invalid',
  rateLimit: Number(process.env.RATE_LIMIT_PER_MINUTE || 30),
};

if (!config.openRouterKey || config.clients.length === 0) {
  console.error('Set OPENROUTER_API_KEY and CLIENT_TOKENS (name:token, tokens of 16+ characters; see .env.example). Refusing to start.');
  process.exit(1);
}

const OPENROUTER = 'https://openrouter.ai/api/v1';
const allow = createRateLimiter({ limit: config.rateLimit });
const quota = createDailyQuota({ limit: config.dailyLimit });
function audit(entry) {
  if (!config.auditFile) return;
  fs.appendFile(config.auditFile, auditLine({ time: Date.now(), ...entry }) + '\n', () => {});
}

function send(res, status, obj, headers = {}) {
  res.writeHead(status, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store', ...headers });
  res.end(JSON.stringify(obj));
}

function readJson(req, limit = 200000) {
  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks = [];
    req.on('data', (c) => {
      size += c.length;
      if (size > limit) { reject(Object.assign(new Error('too large'), { status: 413 })); req.destroy(); return; }
      chunks.push(c);
    });
    req.on('end', () => { try { resolve(JSON.parse(Buffer.concat(chunks).toString('utf8'))); } catch { reject(Object.assign(new Error('bad json'), { status: 400 })); } });
    req.on('error', reject);
  });
}

const upstreamHeaders = () => ({
  Authorization: `Bearer ${config.openRouterKey}`,
  'Content-Type': 'application/json',
  'HTTP-Referer': config.appUrl,
  'X-Title': 'MediNest Professional',
});

const server = http.createServer(async (req, res) => {
  let url;
  try { url = new URL(req.url, 'http://localhost'); } catch { return send(res, 400, { error: 'Bad request' }); }
  if (req.method === 'GET' && url.pathname === '/health') return send(res, 200, { ok: true });

  const client = authorized(req.headers.authorization, config.clients);
  if (!client) { audit({ client: null, method: req.method, path: url.pathname, status: 401 }); return send(res, 401, { error: 'Unauthorized' }); }
  const rl = allow(client.name);
  if (!rl.ok) { audit({ client: client.name, method: req.method, path: url.pathname, status: 429 }); return send(res, 429, { error: 'Rate limit exceeded' }, { 'Retry-After': String(rl.retryAfterSec) }); }

  try {
    if (req.method === 'GET' && url.pathname === '/v1/config') {
      return send(res, 200, { defaultModel: config.defaultModel, fallbackModels: config.fallbackModels, freeOnly: config.freeOnly });
    }
    if (req.method === 'GET' && url.pathname === '/v1/models') {
      const r = await fetch(`${OPENROUTER}/models`, { headers: upstreamHeaders() });
      if (!r.ok) return send(res, 502, { error: `Model list unavailable (${r.status})` });
      return send(res, 200, { models: filterModels(await r.json(), { allowed: config.allowedModels, freeOnly: config.freeOnly }) });
    }
    if (req.method === 'POST' && url.pathname === '/v1/chat') {
      const built = buildUpstream(await readJson(req), { allowed: config.allowedModels });
      if (built.error) { audit({ client: client.name, method: 'POST', path: '/v1/chat', status: built.status }); return send(res, built.status, { error: built.error }); }
      if (!quota(client.name).ok) { audit({ client: client.name, method: 'POST', path: '/v1/chat', status: 429, model: built.body.model }); return send(res, 429, { error: 'Daily request limit reached for this device' }); }
      const controller = new AbortController();
      res.on('close', () => controller.abort()); // app cancelled: stop the upstream request too
      const r = await fetch(`${OPENROUTER}/chat/completions`, {
        method: 'POST', headers: upstreamHeaders(), body: JSON.stringify(built.body), signal: controller.signal,
      });
      if (!r.ok || !r.body) {
        const retry = r.headers.get('retry-after');
        const status = r.status === 429 ? 429 : r.status === 404 ? 404 : 502;
        audit({ client: client.name, method: 'POST', path: '/v1/chat', status, model: built.body.model });
        return send(res, status, { error: `Upstream error ${r.status}` }, retry ? { 'Retry-After': retry } : {});
      }
      // Audited with the real outcome: only once the upstream model has accepted the request.
      audit({ client: client.name, method: 'POST', path: '/v1/chat', status: 200, model: built.body.model });
      res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-store', Connection: 'keep-alive' });
      // pipeline tears down both ends if either side fails or the app disconnects.
      pipeline(Readable.fromWeb(r.body), res, () => {});
      return undefined;
    }
    return send(res, 404, { error: 'Not found' });
  } catch (e) {
    if (e.name === 'AbortError') return undefined;
    return send(res, e.status || 500, { error: e.status ? e.message : 'Proxy error' });
  }
});

server.listen(config.port, () => console.log(`MediNest AI proxy listening on :${config.port}`));
