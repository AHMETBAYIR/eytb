// eytb — anonim kullanım sayacı, Cloudflare Worker + D1 (ADR-0041).
// Sunucu kiralamadan (ücretsiz plan) çalışır. Uygulama kodu IP okumaz; Cloudflare
// tarafında Workers Logs/observability KAPALI tutulmalı, aksi halde platform logu IP içerebilir.
//
// D1 tablosu:
//   CREATE TABLE installs (
//     id TEXT PRIMARY KEY,
//     first_day TEXT NOT NULL,
//     last_day TEXT NOT NULL,
//     version TEXT NOT NULL,
//     version_code INTEGER NOT NULL,
//     api INTEGER NOT NULL
//   );
// Binding: DB (D1) · İsteğe bağlı secret: STATS_TOKEN

const ALLOWED_KEYS = ['api', 'id', 'version', 'versionCode']
const MAX_BODY = 2048

function json(value, status = 200) {
  return new Response(JSON.stringify(value), {
    status,
    headers: { 'content-type': 'application/json' },
  })
}

function validPayload(p) {
  if (!p || typeof p !== 'object' || Array.isArray(p)) return false
  const keys = Object.keys(p).sort()
  if (keys.length !== ALLOWED_KEYS.length || keys.some((k, i) => k !== ALLOWED_KEYS[i])) return false
  if (typeof p.id !== 'string' || !/^[0-9a-f]{32}$/.test(p.id)) return false
  if (typeof p.version !== 'string' || !/^[0-9A-Za-z._-]{1,32}$/.test(p.version)) return false
  if (!Number.isInteger(p.versionCode) || p.versionCode < 0 || p.versionCode > 1_000_000_000) return false
  if (!Number.isInteger(p.api) || p.api < 1 || p.api > 100) return false
  return true
}

function utcDay(offsetDays = 0) {
  const d = new Date()
  d.setUTCDate(d.getUTCDate() - offsetDays)
  return d.toISOString().slice(0, 10)
}

async function stats(env) {
  const today = utcDay(0)
  const d7 = utcDay(6)
  const d30 = utcDay(29)
  const totals = await env.DB.prepare(
    `SELECT COUNT(*) AS total,
            COALESCE(SUM(CASE WHEN last_day = ?1 THEN 1 ELSE 0 END), 0) AS active1d,
            COALESCE(SUM(CASE WHEN last_day >= ?2 THEN 1 ELSE 0 END), 0) AS active7d,
            COALESCE(SUM(CASE WHEN last_day >= ?3 THEN 1 ELSE 0 END), 0) AS active30d
     FROM installs`,
  ).bind(today, d7, d30).first()
  const versions = await env.DB.prepare(
    `SELECT version, version_code, COUNT(*) AS n
     FROM installs GROUP BY version, version_code ORDER BY version_code DESC`,
  ).all()
  const byVersion = {}
  for (const row of versions.results || []) {
    byVersion[`${row.version} (${row.version_code})`] = row.n
  }
  return {
    totalInstallIds: totals?.total || 0,
    active1d: totals?.active1d || 0,
    active7d: totals?.active7d || 0,
    active30d: totals?.active30d || 0,
    byVersion,
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url)

    if (request.method === 'GET' && url.pathname === '/health') return json({ ok: true })

    if (request.method === 'GET' && url.pathname === '/stats') {
      if (env.STATS_TOKEN && request.headers.get('authorization') !== `Bearer ${env.STATS_TOKEN}`) {
        return new Response(null, { status: 401 })
      }
      return json(await stats(env))
    }

    if (request.method !== 'POST' || url.pathname !== '/ping') {
      return new Response(null, { status: 404 })
    }

    const text = await request.text()
    if (text.length > MAX_BODY) return new Response(null, { status: 400 })
    let payload
    try { payload = JSON.parse(text) } catch { return new Response(null, { status: 400 }) }
    if (!validPayload(payload)) return new Response(null, { status: 400 })

    const day = utcDay(0)
    await env.DB.prepare(
      `INSERT INTO installs (id, first_day, last_day, version, version_code, api)
       VALUES (?1, ?2, ?2, ?3, ?4, ?5)
       ON CONFLICT(id) DO UPDATE SET
         last_day = excluded.last_day,
         version = excluded.version,
         version_code = excluded.version_code,
         api = excluded.api`,
    ).bind(payload.id, day, payload.version, payload.versionCode, payload.api).run()

    return new Response(null, { status: 204 })
  },
}
