'use strict';
const test = require('node:test');
const assert = require('node:assert');
const { list, filterModels, buildUpstream, createRateLimiter, authorized, parseClients, createDailyQuota, auditLine } = require('./lib');

test('list parses env values', () => {
  assert.deepStrictEqual(list(' a, b,,a '), ['a', 'b']);
  assert.deepStrictEqual(list(undefined), []);
});

test('filterModels keeps allowed and free models from the live response', () => {
  const payload = { data: [
    { id: 'x/free-model:free', name: 'Free', pricing: { prompt: '0', completion: '0' }, context_length: 8192 },
    { id: 'y/paid', pricing: { prompt: '0.000001', completion: '0.000002' } },
    { bad: true },
  ] };
  assert.deepStrictEqual(filterModels(payload, { freeOnly: true }).map((m) => m.id), ['x/free-model:free']);
  assert.deepStrictEqual(filterModels(payload, { allowed: ['y/paid'] }).map((m) => m.id), ['y/paid']);
  assert.strictEqual(filterModels(payload).length, 2);
  assert.deepStrictEqual(filterModels(null), []);
});

test('buildUpstream validates and forces streaming with usage', () => {
  const ok = buildUpstream({ model: 'm', messages: [{ role: 'user', content: 'hi' }], max_tokens: 99999 }, { maxTokens: 1000 });
  assert.strictEqual(ok.body.stream, true);
  assert.strictEqual(ok.body.max_tokens, 1000);
  assert.deepStrictEqual(ok.body.usage, { include: true });
  assert.strictEqual(buildUpstream({ model: 'm', messages: [{ role: 'tool', content: 'x' }] }).status, 400);
  assert.strictEqual(buildUpstream({ model: 'z', messages: [{ role: 'user', content: 'x' }] }, { allowed: ['m'] }).status, 403);
  assert.strictEqual(buildUpstream({ model: 'm', messages: [{ role: 'user', content: 'x'.repeat(10) }] }, { maxChars: 5 }).status, 413);
});

test('rate limiter blocks then resets', () => {
  let t = 0;
  const allow = createRateLimiter({ limit: 2, windowMs: 1000, now: () => t });
  assert.ok(allow('a').ok); assert.ok(allow('a').ok);
  const blocked = allow('a');
  assert.strictEqual(blocked.ok, false);
  assert.strictEqual(blocked.retryAfterSec, 1);
  t = 1000;
  assert.ok(allow('a').ok);
});

test('authorized requires a configured bearer token', () => {
  assert.strictEqual(authorized('Bearer abc', ['abc', 'def']).token, 'abc');
  assert.strictEqual(authorized('Bearer nope', ['abc']), null);
  assert.strictEqual(authorized(undefined, ['abc']), null);
  assert.strictEqual(authorized('Bearer abc', []), null);
});

test('clients are named and short tokens are ignored', () => {
  const c = parseClients('reception-tab:0123456789abcdef0123, 0123456789abcdefXYZ0, bad:short');
  assert.deepStrictEqual(c.map((x) => x.name), ['reception-tab', 'client2']);
  assert.strictEqual(authorized('Bearer 0123456789abcdef0123', c).name, 'reception-tab');
  assert.strictEqual(authorized('Bearer short', c), null);
});

test('daily quota resets each UTC day', () => {
  let t = Date.parse('2026-01-01T10:00:00Z');
  const take = createDailyQuota({ limit: 2, now: () => t });
  assert.ok(take('a').ok); assert.ok(take('a').ok); assert.strictEqual(take('a').ok, false);
  assert.ok(take('b').ok);
  t = Date.parse('2026-01-02T00:00:01Z');
  assert.ok(take('a').ok);
  assert.ok(createDailyQuota({ limit: 0 })('x').ok);
});

test('audit lines carry metadata only', () => {
  const line = JSON.parse(auditLine({ time: 0, client: 'tab1', method: 'POST', path: '/v1/chat', status: 200, model: 'm' }));
  assert.deepStrictEqual(Object.keys(line).sort(), ['client', 'method', 'model', 'path', 'status', 'time']);
});

test('max_tokens is clamped to 1..limit', () => {
  const at = (v) => buildUpstream({ model: 'm', messages: [{ role: 'user', content: 'hi' }], max_tokens: v }, { maxTokens: 1000 }).body.max_tokens;
  assert.strictEqual(at(-50), 1);
  assert.strictEqual(at(300), 300);
  assert.strictEqual(at(99999), 1000);
  assert.strictEqual(at('abc'), 1000);
});
