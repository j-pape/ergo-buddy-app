#!/usr/bin/env node
// Records the coach voice per language, with a count of what will be billed and a limit above which nothing is sent.
//   node tools/voice/record.mjs <nl|en> [--max-chars N] [--jobs N] [--rpm N]
//   node tools/voice/record.mjs [<nl|en>] --dry-run                              (characters per language; no key, nothing is sent)
//
// The rendering itself is generate.mjs (credentials, rate limit, cache, publishing: see there). Dutch runs it as it is. English runs a copy of it
// (.generate-en.mjs, written next to it and ignored by git) with the few lines below replaced: its own settings, phrase list and cache, English
// SSML, and no <prosody> element at the normal rate, because Azure bills markup inside <voice> as characters (docs/voice.md).
// generate.mjs itself stays byte for byte the same: its hash is part of the key of the Dutch clip cache in CI.
// Tests: node --test tools/voice/record.test.mjs
import { spawnSync } from 'node:child_process'
import { createHash } from 'node:crypto'
import { existsSync, readFileSync, statSync, writeFileSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))

// maxChars: above this number of billed characters to request, nothing is sent. A little above a full recording of the set.
const LANGUAGES = {
  nl: { config: 'voice.config.json', phrases: 'phrases.nl.json', cache: '.cache', maxChars: 80_000, prosodyAtNormalRate: true },
  en: { config: 'voice.config.en.json', phrases: 'phrases.en.json', cache: '.cache-en', maxChars: 45_000, prosodyAtNormalRate: false },
}
const NORMAL_RATE = '+0%'

/** What turns generate.mjs into the English generator: every text must occur exactly once. */
const ENGLISH = [
  ["resolve(here, 'voice.config.json')", "resolve(here, 'voice.config.en.json')"],
  ["resolve(here, 'phrases.nl.json')", "resolve(here, 'phrases.en.json')"],
  ["resolve(here, '.cache')", "resolve(here, '.cache-en')"],
  ['xml:lang="nl-NL"', 'xml:lang="en-GB"'],
  ['<prosody rate="${xml(rate)}">${xml(text)}</prosody>', '${rate === \'' + NORMAL_RATE + '\' ? xml(text) : `<prosody rate="${xml(rate)}">${xml(text)}</prosody>`}'],
]

class UsageError extends Error {}

const source = () => readFileSync(resolve(here, 'generate.mjs'), 'utf8')
const json = (file) => JSON.parse(readFileSync(resolve(here, file), 'utf8'))

function englishScript() {
  let text = source()
  for (const [from, to] of ENGLISH) {
    const parts = text.split(from)
    if (parts.length !== 2) throw new UsageError(`generate.mjs no longer holds exactly one "${from}": adjust ENGLISH in record.mjs`)
    text = parts.join(to)
  }
  const target = resolve(here, '.generate-en.mjs')
  writeFileSync(target, text)
  return target
}

const xml = (t) => t.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;')
const sha = (t) => createHash('sha256').update(t).digest('hex').slice(0, 20)
const nonEmpty = (f) => existsSync(f) && statSync(f).size > 0

/**
 * What a run of the generator would request: one request per distinct spoken text (the same hashes as in generate.mjs; record.test.mjs holds the
 * two together). Billed is everything inside <voice>, markup included.
 */
function plan(language) {
  const { config, phrases, cache, prosodyAtNormalRate } = LANGUAGES[language]
  const { engine, voice, rate, bitrate, pronunciation = {} } = json(config)
  const filterVersion = /^const FILTER_VERSION = (\d+)$/m.exec(source())?.[1]
  if (!filterVersion) throw new UsageError('FILTER_VERSION not found in generate.mjs')
  const spokenText = (text) =>
    text.replace(/[\p{L}]+/gu, (w) => {
      const to = pronunciation[w.toLowerCase()]
      if (to === undefined) return w
      return w[0] !== w[0].toLowerCase() ? to[0].toUpperCase() + to.slice(1) : to
    })
  const billed = (spoken) => [...(prosodyAtNormalRate || rate !== NORMAL_RATE ? `<prosody rate="${xml(rate)}">${xml(spoken)}</prosody>` : xml(spoken))].length
  const clips = Object.values(json(phrases).clips)
  const units = new Map()
  for (const text of clips) {
    const spoken = spokenText(text)
    const raw = sha(`${engine}|${voice}|${rate}|${spoken}`)
    const cached = [`${sha(`${raw}|${filterVersion}|${bitrate}`)}.ogg`, `${raw}.mp3`].some((f) => nonEmpty(resolve(here, cache, f)))
    units.set(raw, { chars: billed(spoken), cached })
  }
  const all = [...units.values()]
  const missing = all.filter((u) => !u.cached)
  const sum = (list) => list.reduce((s, u) => s + u.chars, 0)
  return { engine, clips: clips.length, texts: all.length, chars: sum(all), toRequest: missing.length, charsToRequest: sum(missing) }
}

const report = (language, p, max) =>
  `${language}: ${p.clips} clips, ${p.texts} texts, ${p.chars} characters for the whole set; ` +
  `to request now: ${p.toRequest} texts, ${p.charsToRequest} characters (limit ${max})`

function main(args) {
  const languages = []
  const options = {}
  let dryRun = false
  for (let i = 0; i < args.length; i++) {
    if (args[i] === '--dry-run') dryRun = true
    else if (['--max-chars', '--jobs', '--rpm'].includes(args[i])) {
      if (!/^\d+$/.test(args[i + 1] ?? '')) throw new UsageError(`${args[i]} needs a whole number`)
      options[args[i].slice(2)] = args[++i]
    } else if (Object.hasOwn(LANGUAGES, args[i])) languages.push(args[i])
    else throw new UsageError(`unknown argument ${args[i]} (languages: ${Object.keys(LANGUAGES).join(', ')}; options: --dry-run, --max-chars, --jobs, --rpm)`)
  }
  if (!dryRun && languages.length !== 1) throw new UsageError(`give one language to record (${Object.keys(LANGUAGES).join(' or ')}), or --dry-run`)
  let over = false
  for (const language of languages.length ? languages : Object.keys(LANGUAGES)) {
    const p = plan(language)
    const max = Number(options['max-chars'] ?? LANGUAGES[language].maxChars)
    console.log(report(language, p, max))
    if (p.charsToRequest > max) {
      over = true
      console.error(`error: ${language} is above the limit of ${max} characters, nothing is sent (--max-chars raises it)`)
    }
  }
  if (over) return 1
  if (dryRun) return 0
  const [language] = languages
  const script = language === 'en' ? englishScript() : resolve(here, 'generate.mjs')
  const passed = ['jobs', 'rpm'].flatMap((o) => (options[o] ? [`--${o}`, options[o]] : []))
  const run = spawnSync(process.execPath, [script, ...passed], { stdio: 'inherit' })
  return run.status ?? 1
}

try {
  process.exit(main(process.argv.slice(2)))
} catch (e) {
  console.error(e instanceof UsageError ? `error: ${e.message}` : (e.stack ?? e))
  process.exit(1)
}
