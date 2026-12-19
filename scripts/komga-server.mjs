#!/usr/bin/env node
// A mock Komga server: the shape of the routes StoryArc's Komga client calls, from memory
// only, so a simulator or an emulator can add a Komga source with no server anywhere.
//
// It is built from Komga's published OpenAPI document, not from a live server. When someone
// points StoryArc at a real Komga and finds a difference, fix it here as well as in the client.
//
// Usage: node scripts/komga-server.mjs [<file.cbz>] [--port 5003]
//        With a file, every book serves that file, so the app can open a downloaded book.
//        node scripts/komga-server.mjs --self-test
//
// Credential: header `X-API-Key: komga-key`, or Basic ada:lovelace. Anything else is 401.
// Address to type in the app: http://localhost:5003 (an emulator reaches the host at
// 10.0.2.2). `http` is allowed for the local network only.

import { readFileSync } from 'node:fs'
import { createServer, request as httpRequest } from 'node:http'

const args = process.argv.slice(2)
const selfTest = args.includes('--self-test')
const portFlag = args.indexOf('--port')
const port = selfTest ? 0 : portFlag >= 0 ? Number(args[portFlag + 1]) : 5003
const filePath = args.find((arg, i) => !arg.startsWith('--') && args[i - 1] !== '--port')
const FILE = filePath ? readFileSync(filePath) : Buffer.from('not a real publication')
const KEY = 'komga-key'
const BASIC = 'Basic ' + Buffer.from('ada:lovelace').toString('base64')

const libraries = [
  { id: 'L1', name: 'Comics', root: '/data/comics', unavailable: false },
  { id: 'L2', name: 'Offline shelf', root: '/mnt/gone', unavailable: true },
]
const series = Array.from({ length: 120 }, (_, i) => ({
  id: `S${i + 1}`,
  libraryId: 'L1',
  name: `series-${i + 1}`,
  booksCount: 2,
  booksReadCount: 0,
  booksInProgressCount: 0,
  deleted: false,
  metadata: { title: `Series ${String(i + 1).padStart(3, '0')}`, status: 'ONGOING', genres: ['Sci-Fi'], tags: [] },
}))
const bookOf = (s, n) => ({
  id: `${s.id}B${n}`,
  seriesId: s.id,
  seriesTitle: s.metadata.title,
  libraryId: s.libraryId,
  name: `${s.name} ${n}`,
  number: n,
  sizeBytes: FILE.length,
  deleted: false,
  media: { status: s.id === 'S2' && n === 2 ? 'ERROR' : 'READY', mediaType: 'application/vnd.comicbook+zip', pagesCount: 30 },
  metadata: { title: '', number: String(n), numberSort: n, authors: [{ name: 'Ann', role: 'writer' }], tags: [] },
})
const progress = new Map()
const withProgress = (book) => ({ ...book, readProgress: progress.get(book.id) })
const booksOf = (s) => [bookOf(s, 1), bookOf(s, 2)].map(withProgress)
const allBooks = () => series.flatMap(booksOf)
const readLists = [{ id: 'R1', name: 'Event', summary: '', bookIds: ['S1B1', 'S2B1'], lastModified: '2026-01-01T00:00:00Z' }]
const collections = [{ id: 'C1', name: 'Favourites', ordered: false, seriesIds: ['S1', 'S2'] }]

const page = (all, url) => {
  const size = Math.min(Number(url.searchParams.get('size') ?? 20), 500)
  const number = Number(url.searchParams.get('page') ?? 0)
  const content = all.slice(number * size, number * size + size)
  return { content, number, size, totalElements: all.length, last: (number + 1) * size >= all.length }
}

const authorised = (request) =>
  request.headers['x-api-key'] === KEY || request.headers.authorization === BASIC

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
    if (!selfTest) console.log(`${request.method} ${url.pathname} ${status}`)
    response.writeHead(status, { 'Content-Type': type })
    response.end(typeof body === 'string' || Buffer.isBuffer(body) ? body : JSON.stringify(body))
  }
  if (!authorised(request)) return send(401, { message: 'Unauthorized' })
  const path = url.pathname
  const book = path.match(/^\/api\/v1\/books\/([^/]+)\/(file|thumbnail|read-progress)$/)
  const oneBook = path.match(/^\/api\/v1\/books\/([^/]+)$/)

  if (path === '/api/v2/users/me') return send(200, { id: 'u1', email: 'ada@example.com', roles: ['USER'] })
  if (path === '/api/v1/libraries') return send(200, libraries)
  if (path === '/api/v1/redirect') {
    response.writeHead(302, { Location: 'http://example.invalid/steal' })
    return response.end()
  }
  if (path === '/api/v1/series') {
    const wanted = url.searchParams.get('library_id')
    return send(200, page(series.filter((s) => !wanted || s.libraryId === wanted), url))
  }
  const one = path.match(/^\/api\/v1\/series\/([^/]+)(\/books|\/thumbnail)?$/)
  if (one) {
    const found = series.find((s) => s.id === one[1])
    if (!found) return send(404, { message: 'not found' })
    if (one[2] === '/books') return send(200, page(booksOf(found), url))
    if (one[2] === '/thumbnail') return send(200, 'PNG', 'image/png')
    return send(200, found)
  }
  if (oneBook) {
    const found = allBooks().find((b) => b.id === oneBook[1])
    return found ? send(200, found) : send(404, { message: 'not found' })
  }
  if (book) {
    const found = allBooks().find((b) => b.id === book[1])
    if (!found) return send(404, { message: 'not found' })
    if (book[2] === 'thumbnail') return send(200, 'PNG', 'image/png')
    if (book[2] === 'file') return send(200, FILE, 'application/vnd.comicbook+zip')
    if (request.method === 'PATCH') {
      const body = JSON.parse((await readBody(request)) || '{}')
      const before = progress.get(found.id) ?? { page: 0, completed: false }
      progress.set(found.id, {
        page: body.page ?? before.page,
        completed: body.completed ?? before.completed,
        readDate: '2026-01-02T00:00:00Z',
        lastModified: '2026-01-02T00:00:00Z',
      })
      return send(204, '')
    }
    if (request.method === 'DELETE') {
      progress.delete(found.id)
      return send(204, '')
    }
  }
  if (path === '/api/v1/readlists') return send(200, page(readLists, url))
  if (path === '/api/v1/collections') return send(200, page(collections, url))
  const list = path.match(/^\/api\/v1\/(readlists|collections)\/([^/]+)\/(books|series|thumbnail)$/)
  if (list) {
    const group = (list[1] === 'readlists' ? readLists : collections).find((g) => g.id === list[2])
    if (!group) return send(404, { message: 'not found' })
    if (list[3] === 'thumbnail') return send(200, 'PNG', 'image/png')
    if (list[3] === 'books') return send(200, page(allBooks().filter((b) => group.bookIds?.includes(b.id)), url))
    return send(200, page(series.filter((s) => group.seriesIds?.includes(s.id)), url))
  }
  return send(404, { message: 'no such route' })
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
    const call = (method, path, { headers = { 'X-API-Key': KEY }, body } = {}) =>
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

    check('no credential is 401', (await call('GET', '/api/v1/libraries', { headers: {} })).status === 401)
    check('a wrong key is 401', (await call('GET', '/api/v1/libraries', { headers: { 'X-API-Key': 'x' } })).status === 401)
    check('Basic is accepted', (await call('GET', '/api/v2/users/me', { headers: { Authorization: BASIC } })).status === 200)
    check('who am I', json(await call('GET', '/api/v2/users/me')).email === 'ada@example.com')
    check('two libraries, one unavailable', json(await call('GET', '/api/v1/libraries')).filter((l) => l.unavailable).length === 1)

    const first = json(await call('GET', '/api/v1/series?library_id=L1&page=0&size=50'))
    const last = json(await call('GET', '/api/v1/series?library_id=L1&page=2&size=50'))
    check('series pages', first.content.length === 50 && first.last === false && last.content.length === 20 && last.last === true)
    check('an unknown library lists nothing', json(await call('GET', '/api/v1/series?library_id=L9')).content.length === 0)
    check('books of a series', json(await call('GET', '/api/v1/series/S1/books')).content.length === 2)
    check('an unknown series is 404', (await call('GET', '/api/v1/series/nope')).status === 404)
    check('an errored book says so', json(await call('GET', '/api/v1/series/S2/books')).content[1].media.status === 'ERROR')

    check('one book is read by its id', json(await call('GET', '/api/v1/books/S1B1')).seriesId === 'S1')
    check('an unknown book is 404', (await call('GET', '/api/v1/books/nope')).status === 404)
    check('the file downloads', (await call('GET', '/api/v1/books/S1B1/file')).text === 'not a real publication')
    check('a cover is an image', (await call('GET', '/api/v1/series/S1/thumbnail')).headers['content-type'] === 'image/png')

    const patch = await call('PATCH', '/api/v1/books/S1B1/read-progress', {
      headers: { 'X-API-Key': KEY, 'Content-Type': 'application/json' },
      body: JSON.stringify({ page: 12, completed: false }),
    })
    const read = json(await call('GET', '/api/v1/series/S1/books')).content[0].readProgress
    check('progress is stored', patch.status === 204 && read.page === 12 && read.completed === false)
    await call('PATCH', '/api/v1/books/S1B1/read-progress', {
      headers: { 'X-API-Key': KEY },
      body: JSON.stringify({ completed: true }),
    })
    const done = json(await call('GET', '/api/v1/series/S1/books')).content[0].readProgress
    check('completed keeps the page', done.completed === true && done.page === 12)
    await call('DELETE', '/api/v1/books/S1B1/read-progress')
    check('unread drops it', json(await call('GET', '/api/v1/series/S1/books')).content[0].readProgress === undefined)

    check('read list books', json(await call('GET', '/api/v1/readlists/R1/books')).content.length === 2)
    check('collection series', json(await call('GET', '/api/v1/collections/C1/series')).content.length === 2)
    check('a redirect is a redirect', (await call('GET', '/api/v1/redirect')).status === 302)

    server.close()
    if (failures.length > 0) {
      console.error(`komga mock self-test failed: ${failures.join('; ')}`)
      process.exit(1)
    }
    console.log(`komga mock self-test: ${run} checks passed`)
  })
} else {
  server.listen(port, '0.0.0.0', () => console.log(`komga mock on http://localhost:${port}  (X-API-Key: ${KEY})`))
}
