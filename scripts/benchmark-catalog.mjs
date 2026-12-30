// Run against a local, isolated demo instance. No orders or accounts are created.
import { performance } from 'node:perf_hooks'
import assert from 'node:assert/strict'

const port = Number(process.argv[2] ?? 8080)
const concurrency = 10
const rounds = 3
const requests = 300

async function sample(path, count) {
  const times = []
  const started = performance.now()
  await Promise.all(Array.from({ length: concurrency }, async () => {
    for (let i = 0; i < count / concurrency; i++) {
      const start = performance.now()
      const response = await fetch(`http://127.0.0.1:${port}/api/catalog/${path}`)
      assert.equal(response.status, 200)
      const result = await response.json()
      times.push(performance.now() - start)
      const stall = Array.isArray(result) ? result.find(s => s.id === 1) : result.stall
      assert.equal(stall.id, 1)
      assert.ok(Number.isInteger(stall.waitingDiners))
      if (process.env.EXPECT_WAITING) assert.equal(stall.waitingDiners, Number(process.env.EXPECT_WAITING))
    }
  }))
  const elapsed = performance.now() - started
  times.sort((a, b) => a - b)
  const pct = p => Number(times[Math.ceil(p * times.length) - 1].toFixed(1))
  return { p50: pct(0.5), p95: pct(0.95), p99: pct(0.99), rps: Math.round(count * 1000 / elapsed) }
}

for (const endpoint of ['canteens/1/stalls', 'stalls/1/menu']) {
  await sample(endpoint, 100)
  for (let round = 1; round <= rounds; round++) {
    console.log(JSON.stringify({ endpoint, round, concurrency, requests, ...await sample(endpoint, requests) }))
  }
}
