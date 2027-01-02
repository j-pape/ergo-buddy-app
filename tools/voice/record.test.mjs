// Tests of record.mjs and iosApp/tools/english-switch.sh: node --test tools/voice/record.test.mjs
// Copies of the scripts run in a temporary tree with the real phrase lists and settings, against a fake Azure server on localhost, with stand-ins for
// ffmpeg and ffprobe on PATH: nothing needs a network or a key, and nothing real is written.
import assert from 'node:assert/strict'
import { spawn, spawnSync } from 'node:child_process'
import { chmodSync, copyFileSync, existsSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs'
import { createServer } from 'node:http'
import { tmpdir } from 'node:os'
import { delimiter, dirname, join } from 'node:path'
import { afterEach, test } from 'node:test'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const json = (file) => JSON.parse(readFileSync(join(here, file), 'utf8'))
const FILES = ['generate.mjs', 'record.mjs', 'voice.config.json', 'voice.config.en.json', 'phrases.nl.json', 'phrases.en.json']

const cleanups = []
afterEach(async () => {
  for (const c of cleanups.splice(0)) await c()
})

function tree() {
  const root = mkdtempSync(join(tmpdir(), 'ergo-record-test-'))
  cleanups.push(() => rmSync(root, { recursive: true, force: true }))
  const voiceDir = join(root, 'tools/voice')
  const bin = join(root, 'bin')
  const home = join(root, 'home')
  for (const d of [voiceDir, bin, home]) mkdirSync(d, { recursive: true })
  for (const f of FILES) copyFileSync(join(here, f), join(voiceDir, f))
  const script = (name, body) => { writeFileSync(join(bin, name), `#!/bin/sh\n${body}\n`); chmodSync(join(bin, name), 0o755) }
  script('ffmpeg', 'while [ $# -gt 1 ]; do [ "$1" = -i ] && in=$2; shift; done; cp "$in" "$1"')
  script('ffprobe', 'echo 0.5')
  const clips = (language) => join(root, json(language === 'nl' ? 'voice.config.json' : 'voice.config.en.json').outDir)
  return { root, voiceDir, bin, home, clips }
}

async function fakeAzure() {
  const bodies = []
  const server = createServer((req, res) => {
    let body = ''
    req.setEncoding('utf8')
    req.on('data', (d) => (body += d))
    req.on('end', () => { bodies.push(body); res.end(`audio:${body}`) })
  })
  await new Promise((r) => server.listen(0, '127.0.0.1', r))
  cleanups.push(() => new Promise((r) => (server.closeAllConnections(), server.close(r))))
  return { bodies, url: `http://127.0.0.1:${server.address().port}/v1` }
}

function run(t, script, args, server) {
  const child = spawn(process.execPath, [join(t.voiceDir, script), ...args], {
    cwd: t.root,
    env: {
      PATH: `${t.bin}${delimiter}${process.env.PATH}`, HOME: t.home,
      ...(server ? { AZURE_SPEECH_KEY: 'not-a-key', AZURE_SPEECH_REGION: 'westeurope', ERGO_VOICE_AZURE_ENDPOINT: server.url } : {}),
    },
  })
  cleanups.unshift(() => child.kill('SIGKILL'))
  let output = ''
  child.stdout.on('data', (d) => (output += d))
  child.stderr.on('data', (d) => (output += d))
  return new Promise((r) => child.on('close', (code) => r({ code, output })))
}
const fast = ['--rpm', '1000000', '--jobs', '8']
/** What Azure bills: everything inside <voice>, markup included. */
const billed = (bodies) => bodies.reduce((s, b) => s + [...b.match(/<voice [^>]*>(.*)<\/voice>/s)[1]].length, 0)
const count = (output, label) => Number(new RegExp(`${label}: .*to request now: \\d+ texts, (\\d+) characters`).exec(output)[1])

test('Dutch sends exactly what generate.mjs sends on its own, and counts it in advance', async () => {
  const direct = tree(), viaRecord = tree()
  const a = await fakeAzure(), b = await fakeAzure()
  assert.equal((await run(direct, 'generate.mjs', fast, a)).code, 0)
  const recorded = await run(viaRecord, 'record.mjs', ['nl', ...fast], b)
  assert.equal(recorded.code, 0, recorded.output)
  assert.deepEqual([...b.bodies].sort(), [...a.bodies].sort())
  assert.equal(count(recorded.output, 'nl'), billed(b.bodies))
  assert.deepEqual(readdirSync(viaRecord.clips('nl')).sort(), readdirSync(direct.clips('nl')).sort())
  assert.equal(readFileSync(join(viaRecord.clips('nl'), 'manifest.json'), 'utf8'), readFileSync(join(direct.clips('nl'), 'manifest.json'), 'utf8'))
  assert.deepEqual(readdirSync(join(viaRecord.voiceDir, '.cache')).sort(), readdirSync(join(direct.voiceDir, '.cache')).sort())

  // and a second run finds everything in the cache
  const again = await run(viaRecord, 'record.mjs', ['nl', ...fast], b)
  assert.equal(again.code, 0, again.output)
  assert.equal(count(again.output, 'nl'), 0)
  assert.equal(b.bodies.length, a.bodies.length)
})

test('English has its own voice, cache and folder and sends the text without prosody', async () => {
  const t = tree()
  const server = await fakeAzure()
  const result = await run(t, 'record.mjs', ['en', ...fast], server)
  assert.equal(result.code, 0, result.output)
  const { voice } = json('voice.config.en.json')
  for (const body of server.bodies) {
    assert.ok(body.startsWith(`<speak version="1.0" xml:lang="en-GB"><voice name="${voice}">`), body)
    assert.ok(!body.includes('<prosody'), body)
  }
  assert.equal(count(result.output, 'en'), billed(server.bodies))
  const manifest = JSON.parse(readFileSync(join(t.clips('en'), 'manifest.json'), 'utf8'))
  assert.equal(manifest.voice, voice)
  assert.deepEqual(manifest.clips.map((c) => c.id).sort(), Object.keys(json('phrases.en.json').clips).sort())
  assert.ok(existsSync(join(t.voiceDir, '.cache-en')))
  assert.ok(!existsSync(join(t.voiceDir, '.cache')), 'the Dutch cache is not touched')
  assert.ok(!existsSync(t.clips('nl')), 'the Dutch clips are not touched')
})

test('above the limit nothing is sent', async () => {
  const t = tree()
  const server = await fakeAzure()
  for (const language of ['nl', 'en']) {
    const result = await run(t, 'record.mjs', [language, '--max-chars', '100'], server)
    assert.equal(result.code, 1)
    assert.match(result.output, /above the limit of 100 characters, nothing is sent/)
  }
  assert.equal(server.bodies.length, 0)
})

test('a dry run prints both languages, needs no key and writes nothing', async () => {
  const t = tree()
  const result = await run(t, 'record.mjs', ['--dry-run'])
  assert.equal(result.code, 0, result.output)
  assert.ok(count(result.output, 'nl') > 0 && count(result.output, 'en') > 0, result.output)
  assert.deepEqual(readdirSync(t.voiceDir).sort(), [...FILES].sort())
  assert.ok(!existsSync(t.clips('nl')) && !existsSync(t.clips('en')))
})

test('a full recording of each language stays under its limit', async () => {
  const result = await run(tree(), 'record.mjs', ['--dry-run'])
  assert.equal(result.code, 0, result.output)
})

test('English stops when generate.mjs no longer has the lines it replaces', async () => {
  const t = tree()
  const server = await fakeAzure()
  const file = join(t.voiceDir, 'generate.mjs')
  writeFileSync(file, readFileSync(file, 'utf8').replace('xml:lang="nl-NL"', 'xml:lang="nl-BE"'))
  const result = await run(t, 'record.mjs', ['en'], server)
  assert.equal(result.code, 1)
  assert.match(result.output, /no longer holds exactly one/)
  assert.equal(server.bodies.length, 0)
})

test('the English switch of the iPhone release build is read from project.yml', () => {
  const t = tree()
  const script = join(here, '../../iosApp/tools/english-switch.sh')
  const read = (debug, release) => {
    const file = join(t.root, 'project.yml')
    writeFileSync(file, `targets:\n  App:\n    settings:\n      configs:\n        Debug:\n          ERGO_ENGLISH_ENABLED: "${debug}"\n        Release:\n          ERGO_ENGLISH_ENABLED: "${release}"\n`)
    return spawnSync('sh', [script, file], { encoding: 'utf8' })
  }
  assert.equal(read('YES', 'NO').stdout, 'NO\n')
  assert.equal(read('NO', 'YES').stdout, 'YES\n')
  assert.equal(read('YES', 'maybe').status, 1)
  assert.equal(spawnSync('sh', [script], { encoding: 'utf8' }).status, 0, 'the real project.yml has the switch')
})

test('voice-record saves the English clips where ios-testflight looks for them', () => {
  const workflow = (name) => readFileSync(join(here, '../../.github/workflows', name), 'utf8')
  const lines = (text, pattern) => [...new Set(text.split('\n').map((l) => l.trim()).filter((l) => pattern.test(l)))]
  const record = workflow('voice-record.yml'), testflight = workflow('ios-testflight.yml')
  const [key] = lines(testflight, /^key: en-voice-/)
  assert.ok(lines(record, /^key: en-voice-/).includes(key), 'the same exact key')
  for (const text of [record, testflight]) {
    assert.ok(lines(text, /^restore-keys:/).includes('restore-keys: en-voice-'))
    assert.ok(lines(text, /^path: /).includes('path: tools/voice/.cache-en'))
  }
})
