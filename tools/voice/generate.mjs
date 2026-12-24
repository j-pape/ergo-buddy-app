#!/usr/bin/env node
// Renders the coach voice clips of Ergo-Buddy: reads tools/voice/phrases.nl.json (clip id -> text, exported from the Kotlin template table by
// the PhraseManifestTest in :core) and writes Ogg Opus clips plus manifest.json into the shared Compose resources.
//
// Usage: node tools/voice/generate.mjs [--engine azure|edge] [--rate +5%] [--voice nl-NL-FennaNeural] [--jobs 4] [--rpm 300] [--out <dir>]
//        node tools/voice/generate.mjs --only <id-prefix> --out <dir outside the app's clip folder>     (trial of a few clips)
//
// The engine comes from voice.config.json. The azure engine (Azure Speech REST API) needs AZURE_SPEECH_KEY and AZURE_SPEECH_REGION, from the
// environment or from ~/.config/ergo-buddy/azure-speech.env (mode 600; never commit or print a key). It sends at most --rpm requests a minute.
// PAID S0 RESOURCE ONLY, never the free F0 tier: the Microsoft Product Terms give the right to use the audio output to paid-tier customers only
// (docs/voice.md). Neither the key nor the cache hash knows the tier, so clips rendered with F0 would be reused silently: if an F0 key was ever
// used here, delete tools/voice/.cache before rendering.
// The edge engine uses edge-tts (Microsoft Edge read-aloud) in a Python venv outside git (tools/voice/.venv),;
// for personal experiments only, a public build refuses its clips. See docs/voice.md.
// Renders are cached by hash of (engine, voice, rate, text) in tools/voice/.cache, so re-runs only render what changed. A full run renders
// everything into the cache first and only then updates the output folder and manifest.json, so a failed or interrupted run changes nothing there.
// Tests: node --test tools/voice/generate.test.mjs
import { spawn } from 'node:child_process'
import { createHash } from 'node:crypto'
import { existsSync, mkdirSync, readFileSync, readdirSync, realpathSync, renameSync, rmSync, statSync, writeFileSync } from 'node:fs'
import { homedir } from 'node:os'
import { basename, dirname, join, resolve, sep } from 'node:path'
import { setTimeout as sleep } from 'node:timers/promises'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const repoRoot = resolve(here, '../..')
const cacheDir = resolve(here, '.cache')
const venv = resolve(here, '.venv')
const edge = resolve(venv, 'bin/edge-tts')

const config = JSON.parse(readFileSync(resolve(here, 'voice.config.json'), 'utf8'))
const appClipDir = resolve(repoRoot, config.outDir)

/** An expected problem: reported as its message only, without a stack trace. */
class UsageError extends Error {}

const OPTIONS = ['engine', 'voice', 'rate', 'only', 'jobs', 'out', 'rpm']
function parseArgs(args) {
  const values = {}
  for (let i = 0; i < args.length; i += 2) {
    const name = args[i].slice(2)
    if (!args[i].startsWith('--') || !OPTIONS.includes(name)) throw new UsageError(`unknown argument ${args[i]} (options: --${OPTIONS.join(', --')})`)
    if (!args[i + 1] || args[i + 1].startsWith('--')) throw new UsageError(`${args[i]} needs a value`)
    values[name] = args[i + 1]
  }
  return values
}

let engine, voice, rate, only, jobs, rpm, outDir
/** Reads and checks the command line; throws before anything is written. */
function configure() {
  const a = parseArgs(process.argv.slice(2))
  engine = a.engine ?? config.engine
  voice = a.voice ?? config.voice
  rate = a.rate ?? config.rate
  only = a.only ?? ''
  jobs = Number(a.jobs ?? 4)
  rpm = Number(a.rpm ?? 300) // S0 allows far more; this is gentle and renders everything in a few minutes
  outDir = a.out ? resolve(a.out) : appClipDir
  if (engine !== 'edge' && engine !== 'azure') throw new UsageError(`unknown engine ${engine} (azure or edge)`)
  if (!Number.isInteger(jobs) || jobs < 1) throw new UsageError('--jobs must be a whole number of at least 1')
  if (!(rpm > 0 && Number.isFinite(rpm))) throw new UsageError('--rpm must be a number above 0 (requests per minute)')
  // a partial run writes clips without a manifest: in the app's folder that would mix engines behind a manifest that names only one
  if (only && (!a.out || `${canonical(outDir)}${sep}`.startsWith(`${canonical(appClipDir)}${sep}`))) {
    throw new UsageError(`--only is a trial run: give --out <folder> outside the app's clip folder (${appClipDir})`)
  }
}

/** The path with symlinks resolved, also when its last parts do not exist yet. */
function canonical(path) {
  if (existsSync(path)) return realpathSync(path)
  const parent = dirname(path)
  return parent === path ? path : join(canonical(parent), basename(path))
}

// Pronunciation map (whole word, case-insensitive; a leading capital is kept): the text sent to the voice differs from the displayed text.
// The device-TTS fallback and everything on screen keep the normal spelling. See docs/voice.md.
const pronunciation = config.pronunciation ?? {}
const synthesisText = (text) =>
  text.replace(/[\p{L}]+/gu, (w) => {
    const to = pronunciation[w.toLowerCase()]
    if (to === undefined) return w
    return w[0] !== w[0].toLowerCase() ? to[0].toUpperCase() + to.slice(1) : to
  })
const phrases = JSON.parse(readFileSync(resolve(here, 'phrases.nl.json'), 'utf8')).clips

// bump when the trimming filter in encode() changes, so cached encodes are redone (raw speech stays cached)
const FILTER_VERSION = 2
const sha = (t) => createHash('sha256').update(t).digest('hex').slice(0, 20)
function run(cmd, a, o = {}) {
  return new Promise((res, rej) => {
    const c = spawn(cmd, a, { stdio: ['ignore', 'pipe', 'pipe'], env: { ...process.env, ...(o.env ?? {}) } })
    let out = '', err = ''
    c.stdout.on('data', (d) => (out += d))
    c.stderr.on('data', (d) => (err += d))
    c.on('error', rej)
    c.on('close', (code) => (code === 0 ? res(out) : rej(new Error(`${cmd} ${a.join(' ').slice(0, 200)} -> exit ${code}\n${err.slice(-1000)}`))))
  })
}
const ffmpeg = (a) => run('ffmpeg', ['-y', '-v', 'error', '-nostdin', ...a])
const duration = async (f) => parseFloat((await run('ffprobe', ['-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', f])).trim())

async function ensureVenv() {
  if (existsSync(edge)) return
  try {
    await run('python3', ['-m', 'venv', venv])
  } catch {
    await run('python3', ['-m', 'venv', '--without-pip', venv])
    mkdirSync(cacheDir, { recursive: true })
    const pip = resolve(cacheDir, 'get-pip.py')
    await run('curl', ['-sSL', 'https://bootstrap.pypa.io/get-pip.py', '-o', pip])
    await run(resolve(venv, 'bin/python'), [pip, '-q'])
  }
  await run(resolve(venv, 'bin/pip'), ['install', '-q', 'edge-tts'])
}

// ---- Azure Speech ----

const CREDENTIALS_FILE = '~/.config/ergo-buddy/azure-speech.env'
let azure // { key, url }, set by loadAzure()
/** Removes the key from any text that is about to be printed. */
const redact = (text) => (azure?.key ? String(text).replaceAll(azure.key, '<key>') : String(text))

/** KEY=value lines, optionally quoted, with # comments. */
function readEnvFile(file) {
  if (!existsSync(file)) return {}
  if (statSync(file).mode & 0o044) throw new UsageError(`${file} is readable by other users; run: chmod 600 ${file}`)
  const values = {}
  for (const line of readFileSync(file, 'utf8').split(/\r?\n/)) {
    const m = /^\s*(?:export\s+)?([A-Za-z_]\w*)\s*=\s*(?:"([^"]*)"|'([^']*)'|(.*?))\s*(?:(?<=\s)#.*)?$/.exec(line)
    if (m) values[m[1]] = m[2] ?? m[3] ?? m[4]
  }
  return values
}

/** The endpoint override is for the tests only and may point nowhere but this machine, so the key cannot be sent elsewhere. */
function testEndpoint(value) {
  const url = URL.canParse(value) ? new URL(value) : undefined
  if (!url || !['http:', 'https:'].includes(url.protocol) || !['localhost', '127.0.0.1', '[::1]'].includes(url.hostname)) {
    throw new UsageError('ERGO_VOICE_AZURE_ENDPOINT is for testing only and must be a localhost URL')
  }
  console.log(`using the test endpoint ${url.origin}, not Azure`)
  return url.href
}

function loadAzure() {
  let key = process.env.AZURE_SPEECH_KEY?.trim()
  let region = process.env.AZURE_SPEECH_REGION?.trim()
  delete process.env.AZURE_SPEECH_KEY // child processes (ffmpeg) do not need it
  if (!key || !region) {
    const file = readEnvFile(resolve(homedir(), '.config/ergo-buddy/azure-speech.env'))
    key ||= file.AZURE_SPEECH_KEY?.trim()
    region ||= file.AZURE_SPEECH_REGION?.trim()
  }
  const missing = [!key && 'AZURE_SPEECH_KEY', !region && 'AZURE_SPEECH_REGION'].filter(Boolean)
  if (missing.length) throw new UsageError(`azure engine: ${missing.join(' and ')} missing; set it in the environment or in ${CREDENTIALS_FILE} (chmod 600)`)
  // neither value is echoed: one may hold the other by mistake, and fetch() quotes an invalid header value in its error
  if (!/^[\x21-\x7e]+$/.test(key)) throw new UsageError('AZURE_SPEECH_KEY contains spaces or other characters that a key cannot have')
  if (!/^[a-z][a-z0-9]{1,30}$/.test(region)) throw new UsageError('AZURE_SPEECH_REGION must be the short region name, such as westeurope')
  const override = process.env.ERGO_VOICE_AZURE_ENDPOINT
  azure = { key, url: override ? testEndpoint(override) : `https://${region}.tts.speech.microsoft.com/cognitiveservices/v1` }
}

// One rate limit for all workers: requests start at least `interval` apart (with a small margin for network jitter).
const interval = () => (60_000 / rpm) * 1.02
const abort = new AbortController() // the first failure ends every wait and request
let nextSlot = 0, pausedUntil = 0
async function rateSlot() {
  for (;;) {
    const wait = Math.max(nextSlot, pausedUntil) - Date.now()
    if (wait <= 0) break
    await sleep(wait, undefined, { signal: abort.signal })
  }
  abort.signal.throwIfAborted()
  nextSlot = Date.now() + interval()
}

const MAX_ATTEMPTS = 8
const MAX_RETRY_AFTER_MS = 10 * 60_000
/** Retry-After is a number of seconds or an HTTP date. */
function retryAfterMs(header) {
  if (!header) return undefined
  const ms = /^\d+$/.test(header.trim()) ? Number(header) * 1000 : Date.parse(header) - Date.now()
  return Number.isNaN(ms) ? undefined : Math.max(0, ms)
}

const xml = (t) => t.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;')

/** One text -> mp3 bytes. Retries 429, 5xx and network errors; anything else ends the run. */
async function azureSpeech(text) {
  const ssml = `<speak version="1.0" xml:lang="nl-NL"><voice name="${xml(voice)}"><prosody rate="${xml(rate)}">${xml(text)}</prosody></voice></speak>`
  for (let attempt = 1; ; attempt++) {
    await rateSlot()
    let problem, retryAfter
    try {
      const r = await fetch(azure.url, {
        method: 'POST',
        headers: { 'Ocp-Apim-Subscription-Key': azure.key, 'Content-Type': 'application/ssml+xml', 'X-Microsoft-OutputFormat': 'audio-24khz-96kbitrate-mono-mp3', 'User-Agent': 'ergo-buddy-voice' },
        body: ssml,
        redirect: 'manual', // never pass the key on to another address
        signal: AbortSignal.any([abort.signal, AbortSignal.timeout(60_000)]),
      })
      if (r.ok) {
        const audio = Buffer.from(await r.arrayBuffer())
        if (audio.length) return audio
        problem = 'an empty response'
      } else {
        const detail = redact(await r.text()).trim().slice(0, 300)
        problem = `HTTP ${r.status}${detail ? `: ${detail}` : ''}`
        if (r.status !== 429 && r.status !== 408 && r.status < 500) {
          const hint = r.status === 401 || r.status === 403 ? 'check that the key and the region belong to the same Speech resource'
            : r.status === 400 ? `check the voice name (${voice}) and the rate (${rate})` : 'not retried'
          throw new UsageError(`Azure refused the request, ${hint}. ${problem}`)
        }
        retryAfter = retryAfterMs(r.headers.get('retry-after'))
      }
    } catch (e) {
      if (e instanceof UsageError || abort.signal.aborted) throw e
      problem = `network error: ${e.cause?.code ?? e.name}`
    }
    if (attempt >= MAX_ATTEMPTS) throw new UsageError(`Azure still fails after ${attempt} attempts, run again later to resume. Last: ${problem}`)
    if (retryAfter > MAX_RETRY_AFTER_MS) throw new UsageError(`Azure asks to wait ${Math.round(retryAfter / 60_000)} minutes, run again later to resume. ${problem}`)
    const wait = retryAfter ?? Math.min(60_000, Math.max(interval(), 1000) * 2 ** (attempt - 1))
    pausedUntil = Math.max(pausedUntil, Date.now() + wait) // the limit is shared, so every worker waits
    console.log(`${redact(problem).split('\n')[0]}; waiting ${(wait / 1000).toFixed(0)} s (attempt ${attempt}/${MAX_ATTEMPTS})`)
  }
}

// ---- rendering ----

const nonEmpty = (f) => existsSync(f) && statSync(f).size > 0
/** Writes through a temporary file, so an interrupted write never leaves a half file under the real name. */
function writeAtomic(target, data) {
  const tmp = `${target}.${process.pid}.tmp`
  writeFileSync(tmp, data)
  renameSync(tmp, target)
}

/** Renders raw speech (mp3) for a text with the chosen engine. */
async function renderRaw(text, target) {
  if (engine === 'azure') return writeAtomic(target, await azureSpeech(text))
  const txt = target + '.txt'
  writeFileSync(txt, text)
  await run(edge, ['--voice', voice, `--rate=${rate}`, '--file', txt, '--write-media', target + '.tmp'])
  rmSync(txt)
  if (!nonEmpty(target + '.tmp')) throw new Error('edge-tts returned no audio')
  renameSync(target + '.tmp', target)
}

/** Raw speech -> trimmed mono Ogg Opus with a small fixed tail. */
async function encode(raw, out) {
  // keep only 6 ms of silence at both ends, so clips join like one sentence
  const trim = 'silenceremove=start_periods=1:start_threshold=-50dB:start_silence=0.006'
  const filter = `${trim},areverse,${trim},areverse`
  await ffmpeg(['-i', raw, '-af', filter, '-ac', '1', '-ar', '24000', '-c:a', 'libopus', '-b:a', config.bitrate, '-application', 'voip', out + '.tmp.ogg'])
  renameSync(out + '.tmp.ogg', out)
}

/** Raw speech -> encoded clip in the cache. */
async function renderClip(spoken, raw, cached) {
  // edge-tts is flaky and gets a few tries; azureSpeech() does its own retries, so there only a broken download is fetched once more
  const attempts = engine === 'edge' ? 4 : 2
  for (let attempt = 1; ; attempt++) {
    try {
      if (!nonEmpty(raw)) await renderRaw(spoken, raw)
      try {
        await encode(raw, cached)
      } catch (e) {
        rmSync(raw, { force: true })
        throw e
      }
      return
    } catch (e) {
      if (e instanceof UsageError || abort.signal.aborted || attempt >= attempts) throw e
      await sleep(1500 * attempt, undefined, { signal: abort.signal })
    }
  }
}

/** Copies the rendered clips to the output folder; a full run also removes old clips and writes the manifest. */
function publish(entries) {
  mkdirSync(outDir, { recursive: true })
  const manifest = resolve(outDir, 'manifest.json')
  // Without a manifest until everything is in place: a publish that is cut off can then never pass as a complete set of one engine.
  if (!only) rmSync(manifest, { force: true })
  for (const { id, cached } of entries) {
    const ogg = resolve(outDir, `${id}.ogg`)
    const data = readFileSync(cached)
    if (!(existsSync(ogg) && readFileSync(ogg).equals(data))) writeAtomic(ogg, data)
  }
  if (only) return
  // remove clips that are no longer in the phrase list, and leftovers of a publish that was cut off
  for (const f of readdirSync(outDir)) if (f.endsWith('.tmp') || (f.endsWith('.ogg') && !(f.slice(0, -4) in phrases))) rmSync(resolve(outDir, f))
  const clips = entries.map(({ cached, ...e }) => e).sort((a, b) => a.id.localeCompare(b.id))
  writeAtomic(manifest, JSON.stringify({ voice, rate, gapMs: config.gapMs, engine, clips }, null, 1) + '\n')
}

async function main() {
  configure()
  const ids = Object.keys(phrases).filter((id) => id.startsWith(only))
  if (!ids.length) throw new UsageError(`no clip id starts with ${only}`)
  // ids with the same spoken text share one render
  const units = new Map()
  for (const id of ids) {
    const spoken = synthesisText(phrases[id]) // what the voice really gets; the cache hash follows it, so a changed spelling re-renders the clip
    const rawHash = sha(`${engine}|${voice}|${rate}|${spoken}`)
    const hash = sha(`${rawHash}|${FILTER_VERSION}|${config.bitrate}`)
    if (!units.has(hash)) units.set(hash, { spoken, hash, raw: resolve(cacheDir, `${rawHash}.mp3`), cached: resolve(cacheDir, `${hash}.ogg`), ids: [] })
    units.get(hash).ids.push(id)
  }

  let toRequest = [...units.values()].filter((u) => !nonEmpty(u.cached) && !nonEmpty(u.raw)).length
  const timeLeft = () => (engine === 'azure' && toRequest ? `, about ${Math.ceil((toRequest * interval()) / 60_000)} min left` : '')
  if (engine === 'azure') console.log(`${ids.length} clips, ${toRequest} texts to request at most ${rpm} a minute${timeLeft()}`)
  // the key is only needed (and only read) when something has to be requested: with everything in the cache no Azure call is possible
  if (engine === 'azure') { if (toRequest > 0) loadAzure(); else console.log('everything is in the cache: no request to Azure') }
  mkdirSync(cacheDir, { recursive: true })
  if (engine === 'edge') await ensureVenv()

  const entries = []
  let done = 0, rendered = 0, reported = Date.now(), failure
  const queue = [...units.values()]
  async function worker() {
    for (let u; !failure && (u = queue.shift()) !== undefined; ) {
      if (!nonEmpty(u.cached)) {
        const requested = !nonEmpty(u.raw)
        await renderClip(u.spoken, u.raw, u.cached)
        if (requested) toRequest--
        rendered++
      }
      const durationMs = Math.round((await duration(u.cached)) * 1000)
      for (const id of u.ids) {
        const text = phrases[id]
        entries.push({ id, text, ...(u.spoken !== text ? { synthesisText: u.spoken } : {}), voice, rate, hash: u.hash, durationMs, cached: u.cached })
      }
      done += u.ids.length
      if (done === ids.length || done % 50 < u.ids.length || Date.now() - reported > 30_000) {
        console.log(`${done}/${ids.length}${timeLeft()}`)
        reported = Date.now()
      }
    }
  }
  await Promise.all(Array.from({ length: jobs }, () => worker().catch((e) => {
    failure ??= e
    abort.abort()
  })))
  if (failure) throw failure

  // everything is in the cache: only now touch the output folder, and finish that even when Ctrl-C comes in (it takes a second)
  process.on('SIGINT', () => {})
  publish(entries)
  if (only) { console.log(`partial run (--only ${only}): ${entries.length} clips in ${outDir}; manifest and cleanup skipped`); return }
  const total = entries.reduce((s, e) => s + statSync(resolve(outDir, `${e.id}.ogg`)).size, 0)
  console.log(`${entries.length} clips, ${rendered} newly rendered, ${(total / 1e6).toFixed(2)} MB (engine ${engine})`)
}
main().catch((e) => {
  console.error(redact(e instanceof UsageError ? `error: ${e.message}` : (e.stack ?? e)))
  process.exit(1)
})
