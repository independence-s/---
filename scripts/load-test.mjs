// 信大食堂订餐系统 高并发性能测试脚本
//
// 前置条件（在 127.0.0.1:18080 启动后端，并使用 33306 端口的一次性 MySQL）：
//   1. CANTEEN_DEMO_DATA=true 启动后端，生成 demo-diner 等演示账号。
//   2. 复用 demo-diner 的密码散列创建 1000 个账号 load0001..load1000。
//   3. 写入 1980 条 COMPLETED 历史订单：load0001..load0020 各 50 条，load0021..load1000 各 1 条。
//
// 运行：
//   node scripts/load-test.mjs docs/performance-test-results.json
//
// 阶段：NFR-01 基线（20 并发用户，每类 100 个样本）→ 1000 并发菜单查询 → 1000 并发订单查询 → 1000 并发下单。

import http from 'node:http'
import crypto from 'node:crypto'
import fs from 'node:fs'

const HOST = process.env.CANTEEN_LOAD_HOST || '127.0.0.1'
const PORT = Number(process.env.CANTEEN_LOAD_PORT || 18080)
const PASSWORD = process.env.CANTEEN_LOAD_PASSWORD || 'DemoPassword1234'
const DISH = { dishId: 1, quantity: 1, expectedPrice: 13.5 }
const agent = new http.Agent({ keepAlive: true, maxSockets: 2000, maxFreeSockets: 2000 })

function rawReq(session, method, path, bodyText, timeoutMs = 60000) {
  return new Promise((resolve) => {
    const headers = { Accept: 'application/json' }
    if (session.cookie) headers.Cookie = session.cookie
    if (bodyText != null) headers['Content-Type'] = bodyText.startsWith('username=') ? 'application/x-www-form-urlencoded' : 'application/json'
    if (bodyText != null) headers['Content-Length'] = Buffer.byteLength(bodyText)
    if (session.csrf && method !== 'GET') headers[session.csrf.headerName] = session.csrf.token
    const start = performance.now()
    const req = http.request({ host: HOST, port: PORT, path, method, headers, agent }, (res) => {
      const chunks = []
      res.on('data', (c) => chunks.push(c))
      res.on('end', () => {
        const text = Buffer.concat(chunks).toString('utf8')
        const cookies = res.headers['set-cookie'] || []
        for (const c of cookies) {
          const pair = c.split(';')[0]
          const eq = pair.indexOf('=')
          if (eq > 0 && pair.slice(0, eq) === 'JSESSIONID' && pair.slice(eq + 1)) session.cookie = pair
        }
        let body = null
        try { body = text ? JSON.parse(text) : null } catch { body = text }
        resolve({ status: res.statusCode, ms: performance.now() - start, body })
      })
    })
    req.setTimeout(timeoutMs, () => { req.destroy(new Error('timeout')) })
    req.on('error', (e) => resolve({ status: 0, ms: performance.now() - start, error: String(e) }))
    if (bodyText != null) req.write(bodyText)
    req.end()
  })
}

async function getCsrf(session) {
  const r = await rawReq(session, 'GET', '/api/auth/csrf')
  if (r.status !== 200) throw new Error('csrf failed ' + r.status)
  session.csrf = r.body
}

async function login(session, username) {
  await getCsrf(session)
  const form = new URLSearchParams({ username, password: PASSWORD }).toString()
  const r = await rawReq(session, 'POST', '/api/auth/login', form)
  if (r.status !== 204) throw new Error(`login ${username} -> ${r.status}`)
  const me = await rawReq(session, 'GET', '/api/auth/me')
  if (me.status !== 200) throw new Error(`me ${username} -> ${me.status}`)
  await getCsrf(session)
  return session
}

function newSession() { return { cookie: '', csrf: null } }

function stats(samples) {
  const ok = samples.filter(s => !s.error && s.status >= 200 && s.status < 300)
  const ms = samples.filter(s => s.ms != null).map(s => s.ms).sort((a, b) => a - b)
  const pct = p => ms.length ? ms[Math.min(ms.length - 1, Math.ceil(p / 100 * ms.length) - 1)] : null
  const sum = ms.reduce((a, b) => a + b, 0)
  return {
    n: samples.length, success: ok.length, error: samples.length - ok.length,
    avgMs: ms.length ? +(sum / ms.length).toFixed(2) : null,
    p50Ms: pct(50), p90Ms: pct(90), p95Ms: pct(95), p99Ms: pct(99), maxMs: ms.length ? +ms[ms.length - 1].toFixed(2) : null,
    statuses: samples.reduce((m, s) => { const k = String(s.status); m[k] = (m[k] || 0) + 1; return m }, {})
  }
}

async function pool(items, limit, fn) {
  let i = 0
  const out = new Array(items.length)
  await Promise.all(Array.from({ length: Math.min(limit, items.length) }, async () => {
    while (true) {
      const idx = i++
      if (idx >= items.length) break
      out[idx] = await fn(items[idx], idx)
    }
  }))
  return out
}

const report = { environment: { node: process.version, time: new Date().toISOString() }, phases: {} }

async function main() {
  // 1. health + login 1000 load users
  const health = await rawReq(newSession(), 'GET', '/api/health')
  console.log('health', health.status)
  const usernames = Array.from({ length: 1000 }, (_, i) => 'load' + String(i + 1).padStart(4, '0'))
  const sessions = usernames.map(() => newSession())
  const loginStart = performance.now()
  await pool(usernames.map((u, i) => ({ u, i })), 100, async (x) => { await login(sessions[x.i], x.u) })
  const loginMs = performance.now() - loginStart
  console.log('logged in 1000, ms', Math.round(loginMs))
  report.phases.login = { users: 1000, concurrency: 100, totalMs: Math.round(loginMs) }

  // warm up
  for (let i = 0; i < 50; i++) await rawReq(sessions[i], 'GET', '/api/catalog/stalls/1/menu')
  for (let i = 0; i < 20; i++) await rawReq(sessions[i], 'GET', '/api/orders')
  console.log('warmup done')

  // 2. NFR-01 baseline: 20 concurrent users, 5 iterations => 100 samples each category
  const b = { menu: [], orders: [], submit: [] }
  const baseStart = performance.now()
  await Promise.all(sessions.slice(0, 20).map(async (s) => {
    for (let k = 0; k < 5; k++) {
      b.menu.push(await rawReq(s, 'GET', '/api/catalog/stalls/1/menu'))
      b.orders.push(await rawReq(s, 'GET', '/api/orders'))
      const body = JSON.stringify({ stallId: 1, requestId: crypto.randomUUID(), items: [DISH] })
      b.submit.push(await rawReq(s, 'POST', '/api/orders', body))
    }
  }))
  report.phases.nfr01 = {
    users: 20, samplesPerCategory: 100, historyOrders: 1980,
    totalMs: Math.round(performance.now() - baseStart),
    menu: stats(b.menu), orders: stats(b.orders), submit: stats(b.submit),
    allSuccess: [...b.menu, ...b.orders, ...b.submit].every(s => !s.error && s.status >= 200 && s.status < 300),
  }
  console.log('NFR01', JSON.stringify(report.phases.nfr01, null, 2))

  // 3. 1000 concurrent: menu
  let t0 = performance.now()
  const m1000 = await Promise.all(sessions.map(s => rawReq(s, 'GET', '/api/catalog/stalls/1/menu')))
  report.phases.concurrent1000Menu = { requests: 1000, totalMs: Math.round(performance.now() - t0), ...stats(m1000) }
  console.log('1000 menu', JSON.stringify(report.phases.concurrent1000Menu))

  // 4. 1000 concurrent: order query
  t0 = performance.now()
  const o1000 = await Promise.all(sessions.map(s => rawReq(s, 'GET', '/api/orders')))
  report.phases.concurrent1000Orders = { requests: 1000, totalMs: Math.round(performance.now() - t0), ...stats(o1000) }
  console.log('1000 orders', JSON.stringify(report.phases.concurrent1000Orders))

  // 5. 1000 concurrent: submit order
  t0 = performance.now()
  const s1000 = await Promise.all(sessions.map(s => rawReq(s, 'POST', '/api/orders',
    JSON.stringify({ stallId: 1, requestId: crypto.randomUUID(), items: [DISH] }))))
  report.phases.concurrent1000Submit = { requests: 1000, totalMs: Math.round(performance.now() - t0), ...stats(s1000) }
  console.log('1000 submit', JSON.stringify(report.phases.concurrent1000Submit))

  fs.writeFileSync(process.argv[2] || 'loadtest-results.json', JSON.stringify(report, null, 2))
  agent.destroy()
}

main().catch(e => { console.error(e); process.exit(1) })
