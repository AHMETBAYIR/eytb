#!/usr/bin/env node
// eytb — anonim kullanım sayacı sunucusu (ADR-0041, 2026-12-18).
// Bağımlılık yok; Node 18+.
//
// Gizlilik sözleşmesi:
//   * Sunucu kodu istek soketinin adresini (IP) OKUMAZ, başlık/çerez saklamaz,
//     istek logu tutmaz. Yalnız aşağıdaki dört alanı doğrular ve saklar.
//   * Beklenmeyen fazladan alan gelirse isteği reddeder (yanlışlıkla hassas veri
//     saklanmasın diye whitelist).
//   * /stats yalnız toplu sayı döndürür; kurulum kimliklerini asla listelemez.
//
// Ortam değişkenleri:
//   USAGE_PORT (8787) · USAGE_HOST (0.0.0.0) · USAGE_DATA (./usage-data.json)
//   USAGE_STATS_TOKEN (boşsa /stats herkese açık; doluysa Authorization: Bearer ...)

import http from 'node:http'
import fs from 'node:fs'
import path from 'node:path'

const PORT = Number(process.env.USAGE_PORT || 8787)
const HOST = process.env.USAGE_HOST || '0.0.0.0'
const DATA = path.resolve(process.env.USAGE_DATA || './usage-data.json')
const STATS_TOKEN = process.env.USAGE_STATS_TOKEN || ''
const MAX_BODY = 2048
const ALLOWED_KEYS = ['api', 'id', 'version', 'versionCode']

let installs = {}
try {
  const parsed = JSON.parse(fs.readFileSync(DATA, 'utf8'))
  if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) installs = parsed
} catch {
  installs = {}
}

const dayUtc = (ms = Date.now()) => new Date(ms).toISOString().slice(0, 10)

function save() {
  const tmp = `${DATA}.tmp`
  fs.writeFileSync(tmp, JSON.stringify(installs), { mode: 0o600 })
  fs.renameSync(tmp, DATA)
  try { fs.chmodSync(DATA, 0o600) } catch {}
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

function stats() {
  const today = dayUtc()
  const cutoff = (days) => {
    const d = new Date()
    d.setUTCDate(d.getUTCDate() - (days - 1))
    return d.toISOString().slice(0, 10)
  }
  const d1 = cutoff(1), d7 = cutoff(7), d30 = cutoff(30)
  const byVersion = {}
  let active1d = 0, active7d = 0, active30d = 0
  for (const rec of Object.values(installs)) {
    if (rec.lastDay === d1) active1d++
    if (rec.lastDay >= d7) active7d++
    if (rec.lastDay >= d30) active30d++
    const key = `${rec.version} (${rec.versionCode})`
    byVersion[key] = (byVersion[key] || 0) + 1
  }
  return { totalInstallIds: Object.keys(installs).length, active1d, active7d, active30d, byVersion }
}

const server = http.createServer((req, res) => {
  // Bilinçli olarak req.socket.remoteAddress / x-forwarded-for / çerez okunmaz.
  if (req.method === 'GET' && req.url === '/health') {
    res.writeHead(200, { 'content-type': 'application/json' })
    res.end('{"ok":true}')
    return
  }
  if (req.method === 'GET' && req.url === '/stats') {
    if (STATS_TOKEN && req.headers.authorization !== `Bearer ${STATS_TOKEN}`) {
      res.writeHead(401)
      res.end()
      return
    }
    res.writeHead(200, { 'content-type': 'application/json' })
    res.end(JSON.stringify(stats()))
    return
  }
  if (req.method !== 'POST' || req.url !== '/ping') {
    res.writeHead(404)
    res.end()
    return
  }
  let body = ''
  let tooBig = false
  req.setEncoding('utf8')
  req.on('data', (chunk) => {
    body += chunk
    if (body.length > MAX_BODY) {
      tooBig = true
      req.destroy()
    }
  })
  req.on('end', () => {
    if (tooBig) return
    let payload
    try { payload = JSON.parse(body) } catch {
      res.writeHead(400)
      res.end()
      return
    }
    if (!validPayload(payload)) {
      res.writeHead(400)
      res.end()
      return
    }
    const day = dayUtc()
    const prev = installs[payload.id]
    installs[payload.id] = {
      firstDay: prev?.firstDay || day,
      lastDay: day,
      version: payload.version,
      versionCode: payload.versionCode,
      api: payload.api,
    }
    save()
    res.writeHead(204)
    res.end()
  })
  req.on('error', () => {})
})

server.listen(PORT, HOST, () => {
  console.log(`eytb usage-counter http://${HOST}:${PORT} (data: ${DATA})`)
})
