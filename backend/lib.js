'use strict';
// Pure helpers for the MediNest AI proxy (unit-tested with `node --test`).

/** Parses a comma-separated env value into a trimmed, de-duplicated list. */
function list(value) {
  return [...new Set(String(value || '').split(',').map((s) => s.trim()).filter(Boolean))];
}

/** True when OpenRouter reports zero prompt and completion pricing. */
function isFree(model) {
  const p = model && model.pricing;
  return !!p && Number(p.prompt) === 0 && Number(p.completion) === 0;
}

/**
 * Reduces OpenRouter's /models response to what the app needs. When `allowed` is non-empty only those ids are kept;
 * `freeOnly` keeps zero-priced models. Availability is whatever OpenRouter reports now; nothing is hard-coded.
 */
function filterModels(payload, { allowed = [], freeOnly = false } = {}) {
  const data = Array.isArray(payload && payload.data) ? payload.data : [];
  return data
    .filter((m) => m && typeof m.id === 'string')
    .filter((m) => allowed.length === 0 || allowed.includes(m.id))
    .filter((m) => !freeOnly || isFree(m))
    .map((m) => ({
      id: m.id,
      name: m.name || m.id,
      contextLength: m.context_length || null,
      free: isFree(m),
    }))
    .sort((a, b) => a.id.localeCompare(b.id));
}

/**
 * Validates the chat request from the app and builds the upstream body. Rejects models outside the allow-list
 * (when configured) and oversized payloads. Returns { body } or { error, status }.
 */
function buildUpstream(req, { allowed = [], maxChars = 60000, maxTokens = 1500 } = {}) {
  if (!req || typeof req !== 'object') return { error: 'Invalid JSON body', status: 400 };
  const { model, messages } = req;
  if (typeof model !== 'string' || !model) return { error: 'model is required', status: 400 };
  if (allowed.length > 0 && !allowed.includes(model)) return { error: 'Model not allowed by this clinic proxy', status: 403 };
  if (!Array.isArray(messages) || messages.length === 0) return { error: 'messages are required', status: 400 };
  const roles = new Set(['system', 'user', 'assistant']);
  let total = 0;
  for (const m of messages) {
    if (!m || !roles.has(m.role) || typeof m.content !== 'string') return { error: 'Invalid message', status: 400 };
    total += m.content.length;
  }
  if (total > maxChars) return { error: 'Request too large', status: 413 };
  return {
    body: {
      model,
      messages: messages.map((m) => ({ role: m.role, content: m.content })),
      stream: true,
      max_tokens: Math.min(Number(req.max_tokens) || maxTokens, maxTokens),
      temperature: 0.2,
      usage: { include: true },
    },
  };
}

/** Fixed-window rate limiter keyed by client token. */
function createRateLimiter({ limit = 30, windowMs = 60000, now = () => Date.now() } = {}) {
  const hits = new Map();
  return function allow(key) {
    const t = now();
    const entry = hits.get(key);
    if (!entry || t - entry.start >= windowMs) {
      hits.set(key, { start: t, count: 1 });
      return { ok: true };
    }
    if (entry.count >= limit) return { ok: false, retryAfterSec: Math.ceil((entry.start + windowMs - t) / 1000) };
    entry.count += 1;
    return { ok: true };
  };
}

/** Constant-time-ish bearer token check against the configured client tokens. */
function authorized(header, tokens) {
  if (!header || !header.startsWith('Bearer ') || tokens.length === 0) return null;
  const given = header.slice(7);
  const crypto = require('crypto');
  for (const t of tokens) {
    const a = Buffer.from(given);
    const b = Buffer.from(t);
    if (a.length === b.length && crypto.timingSafeEqual(a, b)) return t;
  }
  return null;
}

module.exports = { list, isFree, filterModels, buildUpstream, createRateLimiter, authorized };
