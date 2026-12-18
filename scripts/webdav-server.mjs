#!/usr/bin/env node
// Serves a folder over WebDAV, read-only, so a simulator or an emulator can add a WebDAV
// source with no account anywhere.
//
// Usage: node scripts/webdav-server.mjs [folder] [--port 4450]
//        node scripts/webdav-server.mjs --self-test
//
// Routes:
//   /dav/...          the folder. PROPFIND (Depth 0 or 1) and GET with ranged reads.
//   /private/...      the same folder, but 401 until Basic ada:lovelace.
//
// Address to type in the app: http://localhost:4450/dav (an emulator reaches the host at
// 10.0.2.2, so http://10.0.2.2:4450/dav). `http` is allowed for the local network only.

import { createServer, request as httpRequest } from 'node:http'
import { mkdtempSync, readdirSync, readFileSync, statSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join, normalize, sep } from 'node:path'

const args = process.argv.slice(2)
const selfTest = args.includes('--self-test')
const portFlag = args.indexOf('--port')
const port = selfTest ? 0 : portFlag >= 0 ? Number(args[portFlag + 1]) : 4450
const positional = args.filter((arg, i) => !arg.startsWith('--') && args[i - 1] !== '--port')
const root = selfTest ? selfTestFolder() : positional[0] ?? 'packages/test-fixtures/comics'
const AUTH = 'Basic ' + Buffer.from('ada:lovelace').toString('base64')

const escapeXml = (text) => text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
const encodePath = (path) => path.split('/').map(encodeURIComponent).join('/')

/** The file on disk for a URL path, or null when it would leave the folder. */
function resolve(urlPath) {
  const relative = normalize(decodeURIComponent(urlPath).replace(/^\/(dav|private)/, ''))
  const full = join(root, relative)
  return full === root || full.startsWith(root + sep) ? full : null
}

function entry(href, info) {
  const kind = info.isDirectory() ? '<d:collection/>' : ''
  const length = info.isDirectory() ? '' : `<d:getcontentlength>${info.size}</d:getcontentlength>`
  return `<d:response><d:href>${escapeXml(encodePath(href))}</d:href><d:propstat><d:prop>`
    + `<d:resourcetype>${kind}</d:resourcetype>${length}</d:prop>`
    + '<d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>'
}

function propfind(url, full, depth, response) {
  const self = statSync(full)
  const href = url.pathname.endsWith('/') || !self.isDirectory() ? url.pathname : url.pathname + '/'
  let body = entry(href, self)
  if (self.isDirectory() && depth !== '0') {
    for (const name of readdirSync(full).sort()) {
      const info = statSync(join(full, name))
      body += entry(href + name + (info.isDirectory() ? '/' : ''), info)
    }
  }
  response.writeHead(207, { 'Content-Type': 'application/xml; charset=utf-8' })
  response.end(`<?xml version="1.0" encoding="utf-8"?><d:multistatus xmlns:d="DAV:">${body}</d:multistatus>`)
}

function get(request, full, response) {
  const size = statSync(full).size
  const range = /^bytes=(\d*)-(\d*)$/.exec(request.headers.range ?? '')
  const headers = { 'Accept-Ranges': 'bytes', 'Content-Type': 'application/octet-stream' }
  if (!range) {
    response.writeHead(200, { ...headers, 'Content-Length': size })
    return response.end(readFileSync(full))
  }
  const start = range[1] === '' ? Math.max(size - Number(range[2]), 0) : Number(range[1])
  const end = range[1] === '' || range[2] === '' ? size - 1 : Math.min(Number(range[2]), size - 1)
  if (start > end || start >= size) {
    response.writeHead(416, { 'Content-Range': `bytes */${size}` })
    return response.end()
  }
  response.writeHead(206, { ...headers, 'Content-Range': `bytes ${start}-${end}/${size}`, 'Content-Length': end - start + 1 })
  response.end(readFileSync(full).subarray(start, end + 1))
}

const server = createServer((request, response) => {
  const url = new URL(request.url, 'http://localhost')
  if (url.pathname.startsWith('/private') && request.headers.authorization !== AUTH) {
    response.writeHead(401, { 'WWW-Authenticate': 'Basic realm="StoryArc"' })
    return response.end()
  }
  const full = url.pathname.startsWith('/dav') || url.pathname.startsWith('/private') ? resolve(url.pathname) : null
  let info
  try { info = full && statSync(full) } catch { info = null }
  if (!info) {
    response.writeHead(404)
    return response.end()
  }
  if (request.method === 'PROPFIND') return propfind(url, full, request.headers.depth ?? '1', response)
  if ((request.method === 'GET' || request.method === 'HEAD') && info.isFile()) return get(request, full, response)
  response.writeHead(405, { Allow: 'PROPFIND, GET, HEAD' })
  response.end()
})

function selfTestFolder() {
  const folder = mkdtempSync(join(tmpdir(), 'webdav-'))
  writeFileSync(join(folder, 'a.cbz'), Buffer.from(Array.from({ length: 2000 }, (_, n) => n % 251)))
  writeFileSync(join(folder, 'Dr Strange.cbz'), 'x')
  return folder
}

function call(base, method, path, headers = {}) {
  return new Promise((done, fail) => {
    const req = httpRequest(base + path, { method, headers }, (res) => {
      const parts = []
      res.on('data', (part) => parts.push(part))
      res.on('end', () => done({ status: res.statusCode, headers: res.headers, body: Buffer.concat(parts) }))
    })
    req.on('error', fail)
    req.end()
  })
}

async function check() {
  const base = `http://localhost:${server.address().port}`
  const assert = (ok, what) => { if (!ok) throw new Error(`self-test failed: ${what}`) }
  const listing = await call(base, 'PROPFIND', '/dav/', { Depth: '1' })
  const text = listing.body.toString()
  assert(listing.status === 207, 'PROPFIND answers 207')
  assert(text.includes('<d:href>/dav/a.cbz</d:href>') && text.includes('getcontentlength>2000<'), 'lists a file with its length')
  assert(text.includes('/dav/Dr%20Strange.cbz'), 'encodes a name with a space')
  const own = await call(base, 'PROPFIND', '/dav/', { Depth: '0' })
  assert(!own.body.toString().includes('a.cbz'), 'Depth 0 lists the folder alone')
  const ranged = await call(base, 'GET', '/dav/a.cbz', { Range: 'bytes=1000-1015' })
  assert(ranged.status === 206 && ranged.headers['content-range'] === 'bytes 1000-1015/2000', 'a range answers 206')
  assert(ranged.body.equals(Buffer.from(Array.from({ length: 16 }, (_, n) => (1000 + n) % 251))), 'a range holds the right bytes')
  assert((await call(base, 'GET', '/dav/a.cbz', { Range: 'bytes=5000-' })).status === 416, 'a range past the end answers 416')
  assert((await call(base, 'PROPFIND', '/private/')).status === 401, 'private asks for a password')
  const signedIn = await call(base, 'PROPFIND', '/private/', { Authorization: AUTH })
  assert(signedIn.status === 207, 'private lists with the password')
  assert((await call(base, 'GET', '/dav/../x')).status === 404, 'a path outside the folder is 404')
  assert((await call(base, 'PROPFIND', '/dav/missing/')).status === 404, 'a missing folder is 404')
  console.log('webdav-server self-test passed')
}

server.listen(port, () => {
  if (selfTest) {
    check().then(() => server.close(), (error) => { console.error(error.message); process.exitCode = 1; server.close() })
  } else {
    console.log(`WebDAV on http://localhost:${port}/dav serving ${root} (password route: /private, ada:lovelace)`)
  }
})
