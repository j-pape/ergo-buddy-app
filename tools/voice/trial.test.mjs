// Tests of trial.mjs: node --test tools/voice/trial.test.mjs
// The script runs against a fake Azure on localhost, with a stand-in for ffmpeg on PATH: nothing needs a network, a key or ffmpeg.
import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import { chmodSync, existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { createServer } from 'node:http'
import { tmpdir } from 'node:os'
import { delimiter, dirname, join } from 'node:path'
import { afterEach, test } from 'node:test'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const KEY = 'not-a-key'

const cleanups = []
afterEach(async () => {
  for (const c of cleanups.splice(0)) await c()
})

function folder() {
  const dir = mkdtempSync(join(tmpdir(), 'ergo-trial-test-'))
  cleanups.push(() => rmSync(dir, { recursive: true, force: true }))
  // stand-in: writes something to the output file, the last argument
  writeFileSync(join(dir, 'ffmpeg'), "#!/usr/bin/env node\nrequire('fs').writeFileSync(process.argv.at(-1), 'audio')\n")
  chmodSync(join(dir, 'ffmpeg'), 0o755)
  return dir
}

async function fakeAzure() {
  const requests = []
  const server = createServer((req, res) => {
    let body = ''
    req.on('data', (d) => (body += d))
    req.on('end', () => {
      requests.push({ headers: req.headers, body })
      res.end('mp3')
    })
  })
  await new Promise((r) => server.listen(0, '127.0.0.1', r))
  cleanups.push(() => new Promise((r) => (server.closeAllConnections(), server.close(r))))
  return { requests, url: `http://127.0.0.1:${server.address().port}/v1` }
}

async function trial(dir, args, env = {}) {
  const child = spawn(process.execPath, [join(here, 'trial.mjs'), ...args], { env: { PATH: `${dir}${delimiter}${process.env.PATH}`, HOME: dir, ...env } })
  let output = ''
  child.stdout.on('data', (d) => (output += d))
  child.stderr.on('data', (d) => (output += d))
  const code = await new Promise((r) => child.on('close', r))
  assert.ok(!output.includes(KEY), `the key was printed: ${output}`)
  return { code, output }
}

const credentials = (server) => ({ AZURE_SPEECH_KEY: KEY, AZURE_SPEECH_REGION: 'westeurope', ERGO_VOICE_AZURE_ENDPOINT: server.url, ERGO_VOICE_INTERVAL_MS: '0' })

test('a dry run counts the characters and needs no key', async () => {
  const dir = folder()
  const { code, output } = await trial(dir, ['--out', join(dir, 'out'), '--dry-run'])
  assert.equal(code, 0, output)
  assert.match(output, /20 trial lines, \d+ requests, \d+ characters/)
  assert.ok(!existsSync(join(dir, 'out')))
})

test('above the limit nothing is sent', async () => {
  const dir = folder()
  const server = await fakeAzure()
  const { code, output } = await trial(dir, ['--out', join(dir, 'out'), '--max-chars', '100'], credentials(server))
  assert.equal(code, 1)
  assert.match(output, /above the limit of 100 characters: nothing was sent/)
  assert.equal(server.requests.length, 0)
})

test('each clip is recorded once with the pronunciation map, and every line is written', async () => {
  const dir = folder()
  const server = await fakeAzure()
  const { code, output } = await trial(dir, ['--out', join(dir, 'out')], credentials(server))
  assert.equal(code, 0, output)
  const ids = new Set(JSON.parse(readFileSync(join(here, 'trial.en.json'), 'utf8')).lines.flat(2))
  assert.equal(server.requests.length, ids.size)
  const bodies = server.requests.map((r) => r.body).join('\n')
  assert.match(bodies, /en-GB-HollieNeural/)
  assert.match(bodies, /Mon Vontoo/)
  assert.match(bodies, /Mon Blon/)
  assert.equal(server.requests[0].headers['ocp-apim-subscription-key'], KEY)
  const counted = Number(/(\d+) characters/.exec(output)[1])
  const sent = server.requests.reduce((n, r) => n + /<voice name="[^"]*">([\s\S]*)<\/voice>/.exec(r.body)[1].length, 0)
  assert.equal(sent, counted, 'what is logged is what is sent')
  for (let i = 1; i <= 20; i++) assert.ok(existsSync(join(dir, 'out', `line-${String(i).padStart(2, '0')}.mp3`)))
  assert.match(readFileSync(join(dir, 'out', 'lines.txt'), 'utf8'), /Mont Ventoux/)
})
