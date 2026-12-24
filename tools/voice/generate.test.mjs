// Tests of generate.mjs: node --test tools/voice/generate.test.mjs
// Each test runs a copy of the script in a temporary tree (its own phrase list, clip folder, cache and HOME) against a fake Azure server on
// localhost, with stand-ins for ffmpeg and ffprobe on PATH: nothing needs a network, a key or ffmpeg, and nothing real is written.
import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import { chmodSync, copyFileSync, existsSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs'
import { createServer } from 'node:http'
import { tmpdir } from 'node:os'
import { delimiter, dirname, join } from 'node:path'
import { afterEach, test } from 'node:test'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const KEY = 'not-a-key'
const PHRASES = { a_een: 'Een.', b_zone: 'Mooi, je zit weer in de zone!', c_tekens: 'A & B < C > D "E"', d_twee: 'Twee.' }

const cleanups = []
afterEach(async () => {
  for (const c of cleanups.splice(0)) await c()
})

function script(file, body) {
  writeFileSync(file, `#!/usr/bin/env node\n${body}\n`)
  chmodSync(file, 0o755)
}

function tree(phrases = PHRASES) {
  const root = mkdtempSync(join(tmpdir(), 'ergo-voice-test-'))
  cleanups.push(() => rmSync(root, { recursive: true, force: true }))
  const voiceDir = join(root, 'tools/voice')
  const bin = join(root, 'bin')
  const home = join(root, 'home')
  for (const d of [voiceDir, bin, home]) mkdirSync(d, { recursive: true })
  for (const f of ['generate.mjs', 'voice.config.json']) copyFileSync(join(here, f), join(voiceDir, f))
  writeFileSync(join(voiceDir, 'phrases.nl.json'), JSON.stringify({ clips: phrases }))
  script(join(bin, 'ffmpeg'), "const a = process.argv.slice(2); require('fs').copyFileSync(a[a.indexOf('-i') + 1], a.at(-1))")
  script(join(bin, 'ffprobe'), 'console.log(0.5)')
  const appDir = join(root, JSON.parse(readFileSync(join(voiceDir, 'voice.config.json'), 'utf8')).outDir)
  return { root, voiceDir, bin, home, appDir, cache: join(voiceDir, '.cache'), out: join(root, 'out') }
}

/** Fake Azure: `respond(request, index)` may return { status, headers, body } or 'hang'; by default the SSML is echoed as the audio. */
async function fakeAzure(respond = () => undefined) {
  const requests = []
  const server = createServer((req, res) => {
    let body = ''
    req.setEncoding('utf8')
    req.on('data', (d) => (body += d))
    req.on('end', () => {
      const request = { method: req.method, headers: req.headers, body, at: Date.now() }
      requests.push(request)
      const answer = respond(request, requests.length - 1)
      if (answer === 'hang') return
      res.writeHead(answer?.status ?? 200, answer?.headers ?? {})
      res.end(answer ? (answer.body ?? '') : `audio:${body}`)
    })
  })
  await new Promise((r) => server.listen(0, '127.0.0.1', r))
  cleanups.push(() => new Promise((r) => (server.closeAllConnections(), server.close(r))))
  return { requests, url: `http://127.0.0.1:${server.address().port}/v1` }
}

const CREDENTIALS = { AZURE_SPEECH_KEY: KEY, AZURE_SPEECH_REGION: 'westeurope' }

/** Starts the copied script; `env` replaces the default credentials. No output may ever contain the key. */
function start(t, server, args = [], env = CREDENTIALS) {
  const child = spawn(process.execPath, [join(t.voiceDir, 'generate.mjs'), ...args], {
    cwd: t.root,
    env: { PATH: `${t.bin}${delimiter}${process.env.PATH}`, HOME: t.home, ...(server ? { ERGO_VOICE_AZURE_ENDPOINT: server.url } : {}), ...env },
  })
  cleanups.unshift(() => child.kill('SIGKILL'))
  let output = ''
  child.stdout.on('data', (d) => (output += d))
  child.stderr.on('data', (d) => (output += d))
  const done = new Promise((r) => child.on('close', (code, signal) => r({ code, signal, output })))
  done.then(() => assert.ok(!output.includes(KEY), `the key was printed: ${output}`))
  return { child, done }
}
const generate = async (t, server, args, env) => {
  const result = await start(t, server, args, env).done
  assert.ok(!result.output.includes(KEY), 'the key was printed')
  return result
}
const fast = ['--rpm', '6000', '--jobs', '1']

/** Name -> content of every file in a folder. */
const snapshot = (dir) => Object.fromEntries(readdirSync(dir).sort().map((f) => [f, readFileSync(join(dir, f), 'utf8')]))
function oldClips(dir) {
  mkdirSync(dir, { recursive: true })
  writeFileSync(join(dir, 'a_een.ogg'), 'old clip')
  writeFileSync(join(dir, 'z_weg.ogg'), 'removed phrase')
  writeFileSync(join(dir, 'manifest.json'), '{"engine": "edge"}')
  return snapshot(dir)
}
const untouched = (t) => !existsSync(t.appDir) && !existsSync(t.cache)

test('full azure run: headers, SSML, escaping, pronunciation, clips and manifest', async () => {
  const t = tree()
  const server = await fakeAzure()
  oldClips(t.appDir)
  const r = await generate(t, server, ['--rpm', '6000'])
  assert.equal(r.code, 0, r.output)
  assert.equal(server.requests.length, 4)
  for (const { method, headers } of server.requests) {
    assert.equal(method, 'POST')
    assert.equal(headers['ocp-apim-subscription-key'], KEY)
    assert.equal(headers['content-type'], 'application/ssml+xml')
    assert.equal(headers['x-microsoft-outputformat'], 'audio-24khz-96kbitrate-mono-mp3')
    assert.equal(headers['user-agent'], 'ergo-buddy-voice')
  }
  const bodies = server.requests.map((q) => q.body)
  assert.ok(bodies.includes('<speak version="1.0" xml:lang="nl-NL"><voice name="nl-NL-FennaNeural"><prosody rate="+0%">Een.</prosody></voice></speak>'), bodies.join('\n'))
  assert.ok(bodies.some((b) => b.includes('>Mooi, je zit weer in de zône!<')))
  assert.ok(bodies.some((b) => b.includes('>A &amp; B &lt; C &gt; D &quot;E&quot;<')))
  assert.deepEqual(readdirSync(t.appDir).sort(), ['a_een.ogg', 'b_zone.ogg', 'c_tekens.ogg', 'd_twee.ogg', 'manifest.json'])
  const manifest = JSON.parse(readFileSync(join(t.appDir, 'manifest.json'), 'utf8'))
  assert.equal(manifest.engine, 'azure')
  assert.deepEqual(manifest.clips.map((c) => c.id), Object.keys(PHRASES))
  assert.equal(manifest.clips[1].text, PHRASES.b_zone)
  assert.equal(manifest.clips[1].synthesisText, 'Mooi, je zit weer in de zône!')
  assert.equal(manifest.clips[1].durationMs, 500)
  assert.match(r.output, /4 clips, 4 texts to request/)
  assert.match(r.output, /4\/4/)
})

test('identical spoken text is requested once', async () => {
  const t = tree({ a: 'zone', b: 'zône', c: 'zone', d: 'Twee.' })
  const server = await fakeAzure()
  const r = await generate(t, server, fast)
  assert.equal(r.code, 0, r.output)
  assert.equal(server.requests.length, 2)
  assert.equal(readdirSync(t.appDir).filter((f) => f.endsWith('.ogg')).length, 4)
})

test('requests of all workers keep to the rate limit', async () => {
  const t = tree()
  const server = await fakeAzure()
  const r = await generate(t, server, ['--rpm', '200']) // one per 306 ms
  assert.equal(r.code, 0, r.output)
  assert.ok(server.requests.at(-1).at - server.requests[0].at >= 700, 'four requests need three intervals')
  assert.match(r.output, /about 1 min left/)
})

test('429 waits for Retry-After and then succeeds', async () => {
  const t = tree({ a_een: 'Een.' })
  const server = await fakeAzure((_, i) => (i === 0 ? { status: 429, headers: { 'retry-after': '1' } } : undefined))
  const r = await generate(t, server, fast)
  assert.equal(r.code, 0, r.output)
  assert.equal(server.requests.length, 2)
  assert.ok(server.requests[1].at - server.requests[0].at >= 950)
  assert.match(r.output, /HTTP 429; waiting 1 s/)
})

test('server errors and empty responses are retried', async () => {
  const t = tree({ a_een: 'Een.' })
  const server = await fakeAzure((_, i) => [{ status: 503 }, { status: 200, body: '' }][i])
  const r = await generate(t, server, fast)
  assert.equal(r.code, 0, r.output)
  assert.equal(server.requests.length, 3)
  assert.match(r.output, /an empty response/)
})

for (const status of [400, 401, 403]) {
  test(`${status} stops at once, without retries, and hides an echoed key`, async () => {
    const t = tree()
    const server = await fakeAzure(() => ({ status, body: `no access for ${KEY}` }))
    const before = oldClips(t.appDir)
    const r = await generate(t, server, [])
    assert.equal(r.code, 1)
    assert.equal(server.requests.length, 1)
    assert.match(r.output, new RegExp(`Azure refused the request.*HTTP ${status}: no access for <key>`))
    assert.deepEqual(snapshot(t.appDir), before)
  })
}

test('a failed run leaves the output folder unchanged and a re-run resumes from the cache', async () => {
  const t = tree()
  const before = oldClips(t.appDir)
  const broken = await fakeAzure((_, i) => (i === 2 ? { status: 401 } : undefined))
  assert.equal((await generate(t, broken, fast)).code, 1)
  assert.deepEqual(snapshot(t.appDir), before)

  const server = await fakeAzure()
  const r = await generate(t, server, fast)
  assert.equal(r.code, 0, r.output)
  assert.equal(server.requests.length, 2, 'the two clips of the first run come from the cache')
  assert.equal(readdirSync(t.appDir).length, 5)
})

test('Ctrl-C during rendering leaves the output folder unchanged and a re-run resumes', async () => {
  const t = tree()
  const before = oldClips(t.appDir)
  let interrupt
  const hanging = new Promise((r) => (interrupt = r))
  const stuck = await fakeAzure((_, i) => (i === 2 ? (interrupt(), 'hang') : undefined))
  const run = start(t, stuck, fast)
  await hanging
  run.child.kill('SIGINT')
  assert.equal((await run.done).signal, 'SIGINT')
  assert.deepEqual(snapshot(t.appDir), before)

  const server = await fakeAzure()
  assert.equal((await generate(t, server, fast)).code, 0)
  assert.equal(server.requests.length, 2)
})

test('a partial run needs an --out outside the app clip folder', async () => {
  const t = tree()
  const server = await fakeAzure()
  for (const extra of [[], ['--out', t.appDir], ['--out', `${t.appDir}/`], ['--out', join(t.appDir, 'trial')]]) {
    const r = await generate(t, server, ['--only', 'a_', ...extra])
    assert.equal(r.code, 1, r.output)
    assert.match(r.output, /--only is a trial run/)
  }
  assert.equal(server.requests.length, 0)
  assert.ok(untouched(t))

  const r = await generate(t, server, ['--only', 'a_', '--out', t.out])
  assert.equal(r.code, 0, r.output)
  assert.deepEqual(readdirSync(t.out), ['a_een.ogg'])
  assert.ok(!existsSync(t.appDir))
})

test('with everything in the cache no key is needed and nothing is requested', async () => {
  const t = tree()
  const server = await fakeAzure()
  assert.equal((await generate(t, server, fast)).code, 0)
  const before = server.requests.length
  const r = await generate(t, undefined, [], {}) // no key, no region, no endpoint: any request would fail
  assert.equal(r.code, 0, r.output)
  assert.match(r.output, /0 texts to request/)
  assert.match(r.output, /no request to Azure/)
  assert.equal(server.requests.length, before)
})

test('missing credentials fail once, before any file is touched', async () => {
  const t = tree()
  const r = await generate(t, undefined, [], {})
  assert.equal(r.code, 1)
  assert.equal(r.output.match(/error:/g).length, 1)
  assert.match(r.output, /AZURE_SPEECH_KEY and AZURE_SPEECH_REGION missing/)
  assert.ok(untouched(t))
})

function credentialsFile(t, mode, content) {
  const dir = join(t.home, '.config/ergo-buddy')
  mkdirSync(dir, { recursive: true })
  const file = join(dir, 'azure-speech.env')
  writeFileSync(file, content)
  chmodSync(file, mode)
}

test('credentials come from a private file with comments and quotes', async () => {
  const t = tree({ a_een: 'Een.' })
  const server = await fakeAzure()
  credentialsFile(t, 0o600, `# Azure Speech\nAZURE_SPEECH_KEY="${KEY}"\nAZURE_SPEECH_REGION=westeurope # short name\n`)
  const r = await generate(t, server, fast, {})
  assert.equal(r.code, 0, r.output)
  assert.equal(server.requests[0].headers['ocp-apim-subscription-key'], KEY)
})

test('a credentials file that others can read is refused', async () => {
  for (const mode of [0o640, 0o604]) {
    const t = tree()
    const server = await fakeAzure()
    credentialsFile(t, mode, `AZURE_SPEECH_KEY=${KEY}\nAZURE_SPEECH_REGION=westeurope\n`)
    const r = await generate(t, server, [], {})
    assert.equal(r.code, 1)
    assert.match(r.output, /chmod 600/)
    assert.equal(server.requests.length, 0)
    assert.ok(untouched(t))
  }
})

test('a bad region, a bad key and a non-local endpoint are refused without echoing them', async () => {
  const t = tree()
  const cases = [
    [{ ...CREDENTIALS, AZURE_SPEECH_REGION: KEY }, /AZURE_SPEECH_REGION must be/],
    [{ ...CREDENTIALS, AZURE_SPEECH_REGION: 'evil.example/#' }, /AZURE_SPEECH_REGION must be/],
    [{ ...CREDENTIALS, AZURE_SPEECH_KEY: `${KEY}\n${KEY}` }, /AZURE_SPEECH_KEY contains/],
    [{ ...CREDENTIALS, ERGO_VOICE_AZURE_ENDPOINT: 'https://example.com/v1' }, /must be a localhost URL/],
    [{ ...CREDENTIALS, ERGO_VOICE_AZURE_ENDPOINT: 'http://127.0.0.1@example.com/' }, /must be a localhost URL/],
  ]
  for (const [env, message] of cases) {
    const r = await generate(t, undefined, [], env)
    assert.equal(r.code, 1)
    assert.match(r.output, message)
  }
  assert.ok(untouched(t))
})

test('a redirect is not followed', async () => {
  const t = tree({ a_een: 'Een.' })
  const other = await fakeAzure()
  const server = await fakeAzure(() => ({ status: 307, headers: { location: other.url } }))
  assert.equal((await generate(t, server, fast)).code, 1)
  assert.equal(other.requests.length, 0)
})

test('--engine edge still works and needs no key', async () => {
  const t = tree({ a_een: 'Een.' })
  const venv = join(t.voiceDir, '.venv/bin')
  mkdirSync(venv, { recursive: true })
  script(join(venv, 'edge-tts'), "const a = process.argv.slice(2); require('fs').writeFileSync(a[a.indexOf('--write-media') + 1], 'edge audio')")
  const r = await generate(t, undefined, ['--engine', 'edge'], {})
  assert.equal(r.code, 0, r.output)
  assert.equal(JSON.parse(readFileSync(join(t.appDir, 'manifest.json'), 'utf8')).engine, 'edge')
})
