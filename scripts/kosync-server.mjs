#!/usr/bin/env node
// A mock KOReader sync server (kosync), enough of one to drive StoryArc's kosync client against.
//
// It keeps one position per user and book in memory and forgets them when it stops. The routes
// and headers are the ones in KOReader's `kosync.koplugin`: users/auth, syncs/progress.
// When a real server answers differently, fix this file as well as the client.
//
// Usage: node scripts/kosync-server.mjs [--port 5002] [--user ada] [--password secret]
//        node scripts/kosync-server.mjs --self-test

import { createHash } from 'node:crypto'
import { createServer } from 'node:http'
import { strict as assert } from 'node:assert'

const args = process.argv.slice(2)
const selfTest = args.includes('--self-test')
const option = (name, fallback) => {
  const at = args.indexOf(name)
  return at >= 0 ? args[at + 1] : fallback
}
// Port zero for the self-test, so it never meets a mock someone is already watching.
const port = selfTest ? 0 : Number(option('--port', 5002))
const user = option('--user', 'ada')
const key = createHash('md5').update(option('--password', 'secret')).digest('hex')

const positions = new Map()

const server = createServer((request, response) => {
  const reply = (status, body = {}) => {
    // One line for each request, so a device check can see what the app sent. No header is printed.
    if (!selfTest) console.log(`${request.method} ${new URL(request.url, 'http://x').pathname} ${status}`)
    response.writeHead(status, { 'content-type': 'application/json' })
    response.end(JSON.stringify(body))
  }
  const path = new URL(request.url, 'http://x').pathname
  if (request.headers['x-auth-user'] !== user || request.headers['x-auth-key'] !== key) {
    return reply(401, { message: 'Unauthorized' })
  }
  if (request.method === 'GET' && path === '/users/auth') return reply(200, { authorized: 'OK' })
  if (request.method === 'GET' && path.startsWith('/syncs/progress/')) {
    // A book the server has never seen answers an empty object.
    return reply(200, positions.get(decodeURIComponent(path.slice('/syncs/progress/'.length))) ?? {})
  }
  if (request.method === 'PUT' && path === '/syncs/progress') {
    let text = ''
    request.on('data', (chunk) => (text += chunk))
    request.on('end', () => {
      try {
        const body = JSON.parse(text)
        if (!body.document || typeof body.percentage !== 'number') return reply(400, { message: 'Invalid fields' })
        positions.set(body.document, { ...body, timestamp: Math.floor(Date.now() / 1000) })
        reply(200, { document: body.document, timestamp: positions.get(body.document).timestamp })
      } catch {
        reply(400, { message: 'Invalid fields' })
      }
    })
    return
  }
  reply(404, { message: 'Not found' })
})

await new Promise((resolve) => server.listen(port, '127.0.0.1', resolve))
const base = `http://127.0.0.1:${server.address().port}`

if (!selfTest) {
  console.log(`kosync mock on ${base}  user=${user}  password=${option('--password', 'secret')}`)
} else {
  const call = (method, path, body, headers = { 'x-auth-user': user, 'x-auth-key': key }) =>
    fetch(base + path, { method, headers: { ...headers, 'content-type': 'application/json' }, body: body && JSON.stringify(body) })
  assert.equal((await call('GET', '/users/auth')).status, 200)
  assert.equal((await call('GET', '/users/auth', undefined, { 'x-auth-user': user, 'x-auth-key': 'wrong' })).status, 401)
  assert.deepEqual(await (await call('GET', '/syncs/progress/abc')).json(), {})
  assert.equal((await call('PUT', '/syncs/progress', { document: 'abc', progress: '7', percentage: 0.5, device: 'd', device_id: 'x' })).status, 200)
  assert.equal((await (await call('GET', '/syncs/progress/abc')).json()).progress, '7')
  assert.equal((await call('PUT', '/syncs/progress', { document: 'abc' })).status, 400)
  console.log('kosync-server self-test passed')
  server.close()
}
