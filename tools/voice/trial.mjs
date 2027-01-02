#!/usr/bin/env node
// Records the twenty English trial lines (tools/voice/trial.en.json) with Azure Speech, so that the voice and the joins can be heard before the whole set
// is recorded. Each clip is recorded on its own, as the app would have it, and the clips of a line are joined without a gap into line-NN.mp3; the sentences
// of a line have a pause between them. Nothing is written into the app.
//
// Usage: node tools/voice/trial.mjs --out <folder> [--max-chars 3000] [--dry-run]
//
// The number of characters is printed before any request; above the limit nothing is sent. --dry-run stops there and needs no key. Otherwise it needs
// AZURE_SPEECH_KEY and AZURE_SPEECH_REGION in the environment, and ffmpeg. The key is never printed.
import { spawn } from 'node:child_process'
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { dirname, join, resolve } from 'node:path'
import { setTimeout as sleep } from 'node:timers/promises'
import { fileURLToPath } from 'node:url'
import { parseArgs } from 'node:util'

const here = dirname(fileURLToPath(import.meta.url))
const json = (name) => JSON.parse(readFileSync(resolve(here, name), 'utf8'))
const PAUSE_S = 0.6
const MAX_ATTEMPTS = 4

class Stop extends Error {}

const { values: args } = parseArgs({ options: { out: { type: 'string' }, 'max-chars': { type: 'string', default: '3000' }, 'dry-run': { type: 'boolean', default: false } } })

let key // set just before the first request; never printed
const redact = (text) => (key ? String(text).replaceAll(key, '<key>') : String(text))

const config = json('voice.config.en.json')
const phrases = json('phrases.en.json').clips
const lines = json('trial.en.json').lines

// the same whole-word pronunciation map as generate.mjs: what is sent to the voice may be spelled differently from what is shown
const synthesisText = (text) =>
  text.replace(/[\p{L}]+/gu, (w) => {
    const to = (config.pronunciation ?? {})[w.toLowerCase()]
    if (to === undefined) return w
    return w[0] !== w[0].toLowerCase() ? to[0].toUpperCase() + to.slice(1) : to
  })

const xml = (t) => t.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;')
// Azure counts the text and any markup inside <voice>: at the normal rate no <prosody> is needed, so only the text counts
const inVoice = (text) => (config.rate === '+0%' ? xml(text) : `<prosody rate="${xml(config.rate)}">${xml(text)}</prosody>`)
const ssml = (text) => `<speak version="1.0" xml:lang="en-GB"><voice name="${xml(config.voice)}">${inVoice(text)}</voice></speak>`

function endpoint() {
  const region = process.env.AZURE_SPEECH_REGION?.trim()
  const override = process.env.ERGO_VOICE_AZURE_ENDPOINT
  if (override) {
    // for the tests only, and nowhere but this machine, so that the key cannot be sent elsewhere
    const url = new URL(override)
    if (!['localhost', '127.0.0.1', '[::1]'].includes(url.hostname)) throw new Stop('ERGO_VOICE_AZURE_ENDPOINT is for testing only and must be a localhost URL')
    return url.href
  }
  if (!region || !/^[a-z][a-z0-9]{1,30}$/.test(region)) throw new Stop('AZURE_SPEECH_REGION must be set to the short region name, such as westeurope')
  return `https://${region}.tts.speech.microsoft.com/cognitiveservices/v1`
}

async function speech(url, text) {
  for (let attempt = 1; ; attempt++) {
    let problem
    let wait = 5000 * attempt
    try {
      const r = await fetch(url, {
        method: 'POST',
        headers: { 'Ocp-Apim-Subscription-Key': key, 'Content-Type': 'application/ssml+xml', 'X-Microsoft-OutputFormat': 'audio-24khz-96kbitrate-mono-mp3', 'User-Agent': 'ergo-buddy-voice' },
        body: ssml(text),
        redirect: 'manual', // never pass the key on to another address
        signal: AbortSignal.timeout(60_000),
      })
      if (r.ok) {
        const audio = Buffer.from(await r.arrayBuffer())
        if (audio.length) return audio
        problem = 'an empty response'
      } else {
        problem = `HTTP ${r.status}`
        if (r.status !== 429 && r.status !== 408 && r.status < 500) throw new Stop(`Azure refused the request: ${problem}`)
        const after = Number(r.headers.get('retry-after'))
        if (after > 0) wait = Math.min(after, 120) * 1000
      }
    } catch (e) {
      if (e instanceof Stop) throw e
      problem = `network error: ${e.cause?.code ?? e.name}`
    }
    if (attempt >= MAX_ATTEMPTS) throw new Stop(`Azure still fails after ${attempt} attempts: ${problem}`)
    console.log(`${problem}; waiting ${wait / 1000} s`)
    await sleep(wait)
  }
}

function ffmpeg(a) {
  return new Promise((done, fail) => {
    const child = spawn('ffmpeg', ['-y', '-v', 'error', '-nostdin', ...a], { stdio: ['ignore', 'ignore', 'pipe'] })
    let err = ''
    child.stderr.on('data', (d) => (err += d))
    child.on('error', fail)
    child.on('close', (code) => (code === 0 ? done() : fail(new Error(`ffmpeg exit ${code}: ${err.slice(-500)}`))))
  })
}

async function main() {
  if (!args.out) throw new Stop('give --out <folder>')
  const limit = Number(args['max-chars'])
  if (!Number.isInteger(limit) || limit < 1) throw new Stop('--max-chars must be a whole number')
  const ids = [...new Set(lines.flat(2))]
  const missing = ids.filter((id) => phrases[id] === undefined)
  if (missing.length) throw new Stop(`not in phrases.en.json: ${missing.join(', ')}`)
  // what Azure counts: the text (and markup) inside <voice> of every request
  const characters = ids.reduce((n, id) => n + inVoice(synthesisText(phrases[id])).length, 0)
  console.log(`${lines.length} trial lines, ${ids.length} requests, ${characters} characters for ${config.voice} (limit ${limit})`)
  if (characters > limit) throw new Stop(`above the limit of ${limit} characters: nothing was sent`)
  if (args['dry-run']) return

  key = process.env.AZURE_SPEECH_KEY?.trim()
  delete process.env.AZURE_SPEECH_KEY // ffmpeg does not need it
  if (!key || !/^[\x21-\x7e]+$/.test(key)) throw new Stop('AZURE_SPEECH_KEY is missing or is not a key')
  const url = endpoint()
  const interval = Number(process.env.ERGO_VOICE_INTERVAL_MS ?? 3100) // the free tier allows 20 requests a minute
  const work = mkdtempSync(join(tmpdir(), 'ergo-trial-'))
  const out = resolve(args.out)
  mkdirSync(out, { recursive: true })
  try {
    const clips = new Map()
    for (const [i, id] of ids.entries()) {
      if (i > 0) await sleep(interval)
      const raw = join(work, `${id}.mp3`)
      writeFileSync(raw, await speech(url, synthesisText(phrases[id])))
      // trimmed as the app's clips are (6 ms of silence at both ends), so that a joined line sounds as it will in the app
      const clip = join(work, `${id}.wav`)
      const trim = 'silenceremove=start_periods=1:start_threshold=-50dB:start_silence=0.006'
      await ffmpeg(['-i', raw, '-af', `${trim},areverse,${trim},areverse`, '-ac', '1', '-ar', '24000', clip])
      clips.set(id, clip)
    }
    const pause = join(work, 'pause.wav')
    await ffmpeg(['-f', 'lavfi', '-i', 'anullsrc=r=24000:cl=mono', '-t', String(PAUSE_S), pause])
    const list = []
    for (const [i, sentences] of lines.entries()) {
      const name = `line-${String(i + 1).padStart(2, '0')}.mp3`
      const parts = sentences.flatMap((s, j) => [...(j ? [pause] : []), ...s.map((id) => clips.get(id))])
      const concat = join(work, 'concat.txt')
      writeFileSync(concat, parts.map((p) => `file '${p}'`).join('\n') + '\n')
      await ffmpeg(['-f', 'concat', '-safe', '0', '-i', concat, '-b:a', '96k', join(out, name)])
      // "|" is where two recordings are joined, "/" a pause between two sentences
      list.push(`${name}\t${sentences.map((s) => s.map((id) => phrases[id]).join(' | ')).join(' / ')}`)
    }
    writeFileSync(join(out, 'lines.txt'), list.join('\n') + '\n')
    console.log(`wrote ${lines.length} lines to ${args.out}`)
  } finally {
    rmSync(work, { recursive: true, force: true })
  }
}

main().catch((e) => {
  console.error(redact(e instanceof Stop ? e.message : e.stack ?? e))
  process.exitCode = 1
})
