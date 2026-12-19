#!/usr/bin/env node
// A mock Audiobookshelf server: the routes StoryArc's Audiobookshelf client calls, so a simulator
// or an emulator can add a source and play a book with no server anywhere.
//
// It is built from the published API documentation, not from a live server. When someone points
// StoryArc at a real Audiobookshelf and finds a difference, fix it here as well as in the client.
//
// Usage: node scripts/audiobookshelf-server.mjs [<corpus>] [--port 5004]
//        node scripts/audiobookshelf-server.mjs --self-test
//
// With the test-fixture corpus (`packages/test-fixtures`), the books serve real audio: one book
// is `chaptered.m4b` (one file, three chapters), one is `folder-parts` (three files). Without it
// the files are placeholder bytes: the app adds and lists the books but cannot play them.
//
// Sign in as ada / lovelace. The token the server hands back is the only credential it takes, as
// a Bearer header. Address to type in the app: http://localhost:5004 (an emulator reaches the
// host at 10.0.2.2). `http` is allowed for the local network only.

import { createServer, request as httpRequest } from 'node:http'
import { existsSync, readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'

const args = process.argv.slice(2)
const selfTest = args.includes('--self-test')
const portFlag = args.indexOf('--port')
const port = selfTest ? 0 : portFlag >= 0 ? Number(args[portFlag + 1]) : 5004
const corpus = args.find((a, i) => !a.startsWith('--') && args[i - 1] !== '--port')
const TOKEN = 'abs-token'
const PLACEHOLDER = Buffer.from('not real audio')

const audio = (...path) => {
  const file = corpus && join(corpus, 'audiobooks', ...path)
  return file && existsSync(file) ? readFileSync(file) : PLACEHOLDER
}
const partsDir = corpus && join(corpus, 'audiobooks', 'folder-parts')
const partNames = partsDir && existsSync(partsDir) ? readdirSync(partsDir).sort() : ['part1.mp3', 'part2.mp3', 'part10.mp3']

const file = (index, ino, name, duration, bytes) => ({
  index, ino, duration, metadata: { filename: name }, bytes,
})
const books = [
  {
    id: 'li_chaptered', title: 'One file, three chapters', author: 'Ann Author', narrator: 'Nora Narrator',
    files: [file(1, 'f1', 'chaptered.m4b', 30, audio('chaptered.m4b'))],
    chapters: [[0, 10, 'Opening'], [10, 20, 'Middle'], [20, 30, 'End']],
  },
  {
    id: 'li_parts', title: 'Three files', author: 'Ann Author', narrator: null,
    files: partNames.map((name, i) => file(i + 1, `p${i + 1}`, name, 10, audio('folder-parts', name))),
    chapters: [],
  },
  ...Array.from({ length: 118 }, (_, i) => ({
    id: `li_filler_${i + 1}`, title: `Filler ${String(i + 1).padStart(3, '0')}`, author: 'Filler', narrator: null,
    files: [file(1, 'f1', 'filler.mp3', 60, PLACEHOLDER)], chapters: [],
  })),
]
const itemOf = (book, expanded) => ({
  id: book.id,
  media: {
    metadata: { title: book.title, authorName: book.author, narratorName: book.narrator },
    duration: book.files.reduce((sum, f) => sum + f.duration, 0),
    ...(expanded
      ? {
          audioFiles: book.files.map(({ bytes, ...rest }) => rest),
          chapters: book.chapters.map(([start, end, title], id) => ({ id, start, end, title })),
        }
      : {}),
  },
})
const libraries = [
  { id: 'lib_books', name: 'Audiobooks', mediaType: 'book' },
  { id: 'lib_pods', name: 'Podcasts', mediaType: 'podcast' },
]
const progress = new Map()
const pushes = []

const readBody = (request) =>
  new Promise((resolve) => {
    const chunks = []
    request.on('data', (chunk) => chunks.push(chunk))
    request.on('end', () => resolve(Buffer.concat(chunks).toString()))
  })

const server = createServer(async (request, response) => {
  const url = new URL(request.url, 'http://mock')
  const send = (status, body, type = 'application/json') => {
    // One line for each request, so a device check can see what the app asked. No header is printed.
    if (!selfTest) console.log(`${request.method} ${new URL(request.url, 'http://x').pathname} ${status}`)
    response.writeHead(status, { 'Content-Type': type })
    response.end(typeof body === 'string' || Buffer.isBuffer(body) ? body : JSON.stringify(body))
  }
  const path = url.pathname
  if (request.method === 'POST' && path === '/login') {
    const body = JSON.parse((await readBody(request)) || '{}')
    if (body.username !== 'ada' || body.password !== 'lovelace') return send(401, 'Unauthorized', 'text/plain')
    return send(200, { user: { username: 'ada', token: TOKEN } })
  }
  if (request.headers.authorization !== `Bearer ${TOKEN}`) return send(401, 'Unauthorized', 'text/plain')

  if (path === '/api/libraries') return send(200, { libraries })
  const listing = path.match(/^\/api\/libraries\/([^/]+)\/items$/)
  if (listing) {
    const size = Number(url.searchParams.get('limit') ?? 50)
    const number = Number(url.searchParams.get('page') ?? 0)
    const all = listing[1] === 'lib_books' ? books : []
    const results = all.slice(number * size, number * size + size).map((b) => itemOf(b, false))
    return send(200, { results, total: all.length, page: number, limit: size })
  }
  const one = path.match(/^\/api\/items\/([^/]+)(\/cover|\/file\/([^/]+)\/download)?$/)
  if (one) {
    const book = books.find((b) => b.id === one[1])
    if (!book) return send(404, 'Not found', 'text/plain')
    if (one[2] === '/cover') return send(200, 'PNG', 'image/png')
    if (one[3]) {
      const found = book.files.find((f) => f.ino === one[3])
      return found ? send(200, found.bytes, 'application/octet-stream') : send(404, 'Not found', 'text/plain')
    }
    return send(200, itemOf(book, true))
  }
  const mine = path.match(/^\/api\/me\/progress\/([^/]+)$/)
  if (mine) return progress.has(mine[1]) ? send(200, progress.get(mine[1])) : send(404, 'Not found', 'text/plain')
  if (request.method === 'POST' && path === '/api/me/sync-local-progress') {
    const { localMediaProgress = [] } = JSON.parse((await readBody(request)) || '{}')
    for (const entry of localMediaProgress) {
      pushes.push(entry)
      const held = progress.get(entry.libraryItemId)
      if (!held || entry.lastUpdate > held.lastUpdate) {
        progress.set(entry.libraryItemId, {
          libraryItemId: entry.libraryItemId, currentTime: entry.currentTime, duration: entry.duration,
          isFinished: entry.isFinished, lastUpdate: entry.lastUpdate,
        })
      }
    }
    return send(200, { numServerProgressUpdates: localMediaProgress.length })
  }
  return send(404, 'No such route', 'text/plain')
})

if (selfTest) {
  server.listen(0, '127.0.0.1', async () => {
    const base = `http://127.0.0.1:${server.address().port}`
    const failures = []
    let run = 0
    const check = (name, ok) => {
      run += 1
      if (!ok) failures.push(name)
    }
    const call = (method, path, { headers = { Authorization: `Bearer ${TOKEN}` }, body } = {}) =>
      new Promise((resolve, reject) => {
        const req = httpRequest(base + path, { method, headers }, (res) => {
          const chunks = []
          res.on('data', (chunk) => chunks.push(chunk))
          res.on('end', () => resolve({ status: res.statusCode, headers: res.headers, text: Buffer.concat(chunks).toString() }))
        })
        req.on('error', reject)
        req.end(body)
      })
    const json = (r) => JSON.parse(r.text)
    const post = (path, body) =>
      call('POST', path, { headers: { Authorization: `Bearer ${TOKEN}`, 'Content-Type': 'application/json' }, body: JSON.stringify(body) })
    const login = (username, password) =>
      call('POST', '/login', { headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ username, password }) })

    check('a right login hands back the token', json(await login('ada', 'lovelace')).user.token === TOKEN)
    check('a wrong password is 401', (await login('ada', 'nope')).status === 401)
    check('no token is 401', (await call('GET', '/api/libraries', { headers: {} })).status === 401)
    check('a wrong token is 401', (await call('GET', '/api/libraries', { headers: { Authorization: 'Bearer x' } })).status === 401)
    check('both libraries are listed, one is a podcast', json(await call('GET', '/api/libraries')).libraries.length === 2)

    const first = json(await call('GET', '/api/libraries/lib_books/items?limit=50&page=0'))
    const last = json(await call('GET', '/api/libraries/lib_books/items?limit=50&page=2'))
    check('item pages', first.results.length === 50 && first.total === 120 && last.results.length === 20)
    check('the list carries no files', first.results[0].media.audioFiles === undefined)
    const chaptered = json(await call('GET', '/api/items/li_chaptered?expanded=1'))
    check('an expanded item has files and chapters', chaptered.media.audioFiles.length === 1 && chaptered.media.chapters.length === 3)
    check('an expanded item does not leak the bytes', chaptered.media.audioFiles[0].bytes === undefined)
    check('a book of three files', json(await call('GET', '/api/items/li_parts?expanded=1')).media.audioFiles.length === 3)
    check('an unknown item is 404', (await call('GET', '/api/items/nope')).status === 404)
    check('a file downloads', (await call('GET', '/api/items/li_parts/file/p1/download')).text.length > 0)
    check('an unknown file is 404', (await call('GET', '/api/items/li_parts/file/zz/download')).status === 404)
    check('a cover is an image', (await call('GET', '/api/items/li_parts/cover')).headers['content-type'] === 'image/png')

    check('no record is 404', (await call('GET', '/api/me/progress/li_parts')).status === 404)
    await post('/api/me/sync-local-progress', {
      localMediaProgress: [{ libraryItemId: 'li_parts', currentTime: 15, duration: 30, isFinished: false, lastUpdate: 2000 }],
    })
    check('a pushed position is stored', json(await call('GET', '/api/me/progress/li_parts')).currentTime === 15)
    await post('/api/me/sync-local-progress', {
      localMediaProgress: [{ libraryItemId: 'li_parts', currentTime: 5, duration: 30, isFinished: false, lastUpdate: 1000 }],
    })
    check('an older push does not replace the newer record', json(await call('GET', '/api/me/progress/li_parts')).currentTime === 15)
    await post('/api/me/sync-local-progress', {
      localMediaProgress: [{ libraryItemId: 'li_parts', currentTime: 30, duration: 30, isFinished: true, lastUpdate: 3000 }],
    })
    const done = json(await call('GET', '/api/me/progress/li_parts'))
    check('a newer push replaces it and can finish the book', done.currentTime === 30 && done.isFinished === true)
    check('every push was recorded', pushes.length === 3)

    server.close()
    if (failures.length > 0) {
      console.error(`audiobookshelf mock self-test failed: ${failures.join('; ')}`)
      process.exit(1)
    }
    console.log(`audiobookshelf mock self-test: ${run} checks passed`)
  })
} else {
  server.listen(port, '0.0.0.0', () => console.log(`audiobookshelf mock on http://localhost:${port}  (ada / lovelace)`))
}
