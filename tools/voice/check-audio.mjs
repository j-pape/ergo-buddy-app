#!/usr/bin/env node
// Checks a recorded voice set without listening to it: every line of the phrase list has a clip, no clip is empty or silent, each lasts about as long
// as its text takes to say, and none clips. Run it after verify-clips.mjs (which compares the folder with the manifest). Needs ffmpeg.
//   node tools/voice/check-audio.mjs [--lang nl|en] [--drop-bad <cache folder>] [<clip folder>]          (default: en, and the app's clip folder)
// FAILS (exit 1) on a missing, unreadable, empty or silent clip and on a duration that is far off. LISTS, without failing, durations that stand
// out and clips with samples at full scale, to be listened to. --drop-bad removes the failed clips from the render cache, so that the next
// recording asks for exactly those again.
import { execFile } from 'node:child_process'
import { createHash } from 'node:crypto'
import { existsSync, readFileSync, rmSync, statSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { promisify } from 'node:util'

const here = dirname(fileURLToPath(import.meta.url))
const SAMPLE_RATE = 24_000
const SILENT_PEAK_DB = -30 // recorded speech peaks between -8 and -2 dB
const CLIPPED_SAMPLES = 3 // samples at full scale
// A clip takes about 0.3 s plus 0.06 s per letter. The recorded Dutch set lies between 0.65 and 1.85 times that.
const expectedSeconds = (text) => 0.3 + 0.06 * [...text].filter((c) => /[\p{L}\p{N}]/u.test(c)).length
const LIST = { low: 0.6, high: 2.0 }
const FAIL = { low: 0.33, high: 3.0 }

const args = process.argv.slice(2)
const option = (name) => { const i = args.indexOf(name); return i < 0 ? undefined : args.splice(i, 2)[1] }
const language = option('--lang') ?? 'en'
const cache = option('--drop-bad')
if (language !== 'nl' && language !== 'en') { console.error(`unknown language ${language} (nl or en)`); process.exit(1) }
const json = (file) => JSON.parse(readFileSync(file, 'utf8'))
const config = json(resolve(here, language === 'nl' ? 'voice.config.json' : 'voice.config.en.json'))
const dir = resolve(args[0] ?? resolve(here, '../..', config.outDir))
const phrases = json(resolve(here, `phrases.${language}.json`)).clips
const manifest = existsSync(join(dir, 'manifest.json')) ? json(join(dir, 'manifest.json')) : { clips: [] }

const decode = async (file) => {
  const { stdout } = await promisify(execFile)('ffmpeg', ['-v', 'error', '-nostdin', '-i', file, '-f', 'f32le', '-ac', '1', '-ar', String(SAMPLE_RATE), '-'], { encoding: 'buffer', maxBuffer: 1 << 27 })
  return new Float32Array(stdout.buffer.slice(stdout.byteOffset, stdout.byteOffset + stdout.length - (stdout.length % 4)))
}

const failures = [], remarks = [], bad = []
async function check(id, text) {
  const file = join(dir, `${id}.ogg`)
  const fail = (why) => { failures.push(`${id} "${text}": ${why}`); bad.push(id) }
  if (!existsSync(file)) return fail('no clip')
  if (statSync(file).size === 0) return fail('empty file')
  let samples
  try { samples = await decode(file) } catch { return fail('cannot be decoded') }
  if (!samples.length) return fail('no sound data')
  let peak = 0, full = 0
  for (const s of samples) {
    const level = Math.abs(s)
    if (level > peak) peak = level
    if (level >= 0.999) full++
  }
  if (!(20 * Math.log10(peak) >= SILENT_PEAK_DB)) return fail(`silent (peak ${(20 * Math.log10(peak)).toFixed(0)} dB)`)
  const seconds = samples.length / SAMPLE_RATE
  const ratio = seconds / expectedSeconds(text)
  const duration = `lasts ${seconds.toFixed(2)} s, about ${expectedSeconds(text).toFixed(2)} s expected`
  if (ratio < FAIL.low || ratio > FAIL.high) return fail(duration)
  if (ratio < LIST.low || ratio > LIST.high) remarks.push(`${id} "${text}": ${duration}`)
  if (full >= CLIPPED_SAMPLES) remarks.push(`${id} "${text}": clipping, ${full} samples at full scale`)
}

const queue = Object.entries(phrases)
await Promise.all(Array.from({ length: 8 }, async () => { for (let next; (next = queue.shift()); ) await check(...next) }))

if (cache) {
  // the names that generate.mjs gives its renders; check-audio.test.mjs holds the two together
  const sha = (t) => createHash('sha256').update(t).digest('hex').slice(0, 20)
  for (const c of manifest.clips.filter((c) => bad.includes(c.id))) {
    const raw = sha(`${manifest.engine}|${c.voice}|${c.rate}|${c.synthesisText ?? c.text}`)
    for (const f of [`${raw}.mp3`, `${c.hash}.ogg`]) rmSync(resolve(cache, f), { force: true })
  }
}
const list = (title, lines) => console.log([`${title}: ${lines.length}`, ...lines.sort().map((l) => `  ${l}`)].join('\n'))
console.log(`${Object.keys(phrases).length} lines of phrases.${language}.json checked`)
list('to listen to', remarks)
list('failed', failures)
if (failures.length && cache) console.log(`removed the failed clips from ${cache}: the next recording asks for them again`)
process.exit(failures.length ? 1 : 0)
