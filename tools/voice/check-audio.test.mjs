// Tests of check-audio.mjs: node --test tools/voice/check-audio.test.mjs
// The scripts run in a temporary tree with their own small phrase list. The "audio" of the fake Azure server is raw samples, and the stand-in for
// ffmpeg only copies or prints them, so nothing needs a network, a key or ffmpeg.
import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import { chmodSync, copyFileSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs'
import { createServer } from 'node:http'
import { tmpdir } from 'node:os'
import { delimiter, dirname, join } from 'node:path'
import { afterEach, test } from 'node:test'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const config = JSON.parse(readFileSync(join(here, 'voice.config.en.json'), 'utf8'))
const PHRASES = { a_good: 'Well done, keep going.', b_quiet: 'Nice and steady now.', c_short: 'Keep the rhythm going strong.', d_loud: 'Push now.' }
const cleanups = []
afterEach(async () => { for (const c of cleanups.splice(0)) await c() })

/** `seconds` of a square wave at `level`, as f32le at 24 kHz. */
const sound = (seconds, level = 0.5) => Buffer.from(Float32Array.from({ length: Math.round(seconds * 24_000) }, (_, i) => (i % 50 < 25 ? level : -level)).buffer)
const natural = (text) => 0.3 + 0.06 * text.replace(/\W/g, '').length
const audio = (kind, text) => ({
  good: sound(natural(text)),
  quiet: sound(natural(text), 0.001),
  short: sound(natural(text) * 0.1),
  loud: sound(natural(text), 1),
  long: sound(natural(text) * 2.5),
})[kind]

async function setup(kinds) {
  const root = mkdtempSync(join(tmpdir(), 'ergo-audio-test-'))
  cleanups.push(() => rmSync(root, { recursive: true, force: true }))
  const voiceDir = join(root, 'tools/voice')
  const bin = join(root, 'bin')
  for (const d of [voiceDir, bin]) mkdirSync(d, { recursive: true })
  for (const f of ['generate.mjs', 'record.mjs', 'check-audio.mjs', 'voice.config.en.json']) copyFileSync(join(here, f), join(voiceDir, f))
  writeFileSync(join(voiceDir, 'phrases.en.json'), JSON.stringify({ clips: PHRASES }))
  writeFileSync(join(bin, 'ffmpeg'), '#!/bin/sh\nwhile [ $# -gt 1 ]; do [ "$1" = -i ] && in=$2; shift; done\nif [ "$1" = - ]; then cat "$in"; else cp "$in" "$1"; fi\n')
  writeFileSync(join(bin, 'ffprobe'), '#!/bin/sh\necho 1\n')
  for (const f of ['ffmpeg', 'ffprobe']) chmodSync(join(bin, f), 0o755)
  const requested = []
  const server = createServer((req, res) => {
    let body = ''
    req.on('data', (d) => (body += d))
    req.on('end', () => {
      const [id, text] = Object.entries(PHRASES).find(([, t]) => body.includes(`>${t}<`))
      requested.push(id)
      res.end(audio(kinds[id] ?? 'good', text))
    })
  })
  await new Promise((r) => server.listen(0, '127.0.0.1', r))
  cleanups.push(() => new Promise((r) => (server.closeAllConnections(), server.close(r))))
  const run = (script, args) => new Promise((r) => {
    const env = { PATH: `${bin}${delimiter}${process.env.PATH}`, HOME: root, AZURE_SPEECH_KEY: 'not-a-key', AZURE_SPEECH_REGION: 'westeurope', ERGO_VOICE_AZURE_ENDPOINT: `http://127.0.0.1:${server.address().port}/v1` }
    const child = spawn(process.execPath, [join(voiceDir, script), ...args], { env })
    let output = ''
    child.stdout.on('data', (d) => (output += d))
    child.stderr.on('data', (d) => (output += d))
    child.on('close', (code) => r({ code, output }))
  })
  const recorded = await run('record.mjs', ['en', '--rpm', '6000'])
  assert.equal(recorded.code, 0, recorded.output)
  return { run, requested, clips: join(root, config.outDir), cache: join(voiceDir, '.cache-en') }
}

test('a good set passes with nothing to listen to', async () => {
  const t = await setup({})
  const result = await t.run('check-audio.mjs', [])
  assert.equal(result.code, 0, result.output)
  assert.match(result.output, /to listen to: 0\nfailed: 0/)
})

test('a long and a clipping clip are listed without failing', async () => {
  const t = await setup({ a_good: 'long', d_loud: 'loud' })
  const result = await t.run('check-audio.mjs', [])
  assert.equal(result.code, 0, result.output)
  assert.match(result.output, /to listen to: 2\n {2}a_good .*expected\n {2}d_loud .*clipping/)
})

test('silent, cut off, empty and missing clips fail', async () => {
  const t = await setup({ b_quiet: 'quiet', c_short: 'short' })
  writeFileSync(join(t.clips, 'a_good.ogg'), '')
  rmSync(join(t.clips, 'd_loud.ogg'))
  const result = await t.run('check-audio.mjs', [])
  assert.equal(result.code, 1)
  assert.match(result.output, /failed: 4\n {2}a_good .*empty file\n {2}b_quiet .*silent.*\n {2}c_short .*lasts.*\n {2}d_loud .*no clip/)
})

test('--drop-bad makes the next recording ask for exactly the failed clips again', async () => {
  const t = await setup({ b_quiet: 'quiet' })
  const before = readdirSync(t.cache).length
  const result = await t.run('check-audio.mjs', ['--drop-bad', t.cache])
  assert.equal(result.code, 1)
  assert.equal(readdirSync(t.cache).length, before - 2)
  t.requested.length = 0
  assert.equal((await t.run('record.mjs', ['en', '--rpm', '6000'])).code, 0)
  assert.deepEqual(t.requested, ['b_quiet'])
})
