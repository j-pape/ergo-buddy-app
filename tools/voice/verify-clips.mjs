#!/usr/bin/env node
// Checks the clip folder against its manifest.json before the clips go into a release build: the same set of ids (no clip missing, none extra), and every
// clip is an Ogg Opus file of the duration the manifest says. Used after clips were restored from a cache, so that a damaged or swapped cache entry fails the
// build instead of ending up in the app. Needs ffprobe.
//   node tools/voice/verify-clips.mjs [--lang nl|en] [<clip folder> [<phrases file>]]
// The language (default nl) decides the default folder and phrase list. The phrases file has the layout of phrases.nl.json: { "clips": { "<id>": "<text>" } }.
import { execFileSync } from 'node:child_process'
import { existsSync, readFileSync, readdirSync } from 'node:fs'
import { basename, dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const args = process.argv.slice(2)
const language = args[0] === '--lang' ? args.splice(0, 2)[1] : 'nl'
if (language !== 'nl' && language !== 'en') { console.error(`unknown language ${language} (nl or en)`); process.exit(1) }
const config = JSON.parse(readFileSync(resolve(here, language === 'nl' ? 'voice.config.json' : 'voice.config.en.json'), 'utf8'))
const dir = resolve(args[0] ?? resolve(here, '../..', config.outDir))
const manifestFile = resolve(dir, 'manifest.json')
if (!existsSync(manifestFile)) { console.error(`no manifest.json in ${dir}`); process.exit(1) }
const manifest = JSON.parse(readFileSync(manifestFile, 'utf8'))
const phrasesFile = resolve(args[1] ?? resolve(here, `phrases.${language}.json`))
const phrases = JSON.parse(readFileSync(phrasesFile, 'utf8')).clips
if (!phrases || typeof phrases !== 'object' || Object.keys(phrases).length === 0) { console.error('the phrases file has no clips'); process.exit(1) }

const problems = []
const ids = manifest.clips.map((c) => c.id)
for (const id of Object.keys(phrases)) if (!ids.includes(id)) problems.push(`phrase ${id} has no clip in the manifest`)
for (const c of manifest.clips) if (c.text !== phrases[c.id]) problems.push(`clip ${c.id}: the text differs from ${basename(phrasesFile)}`)
const files = readdirSync(dir).filter((f) => f.endsWith('.ogg')).map((f) => f.slice(0, -4))
for (const id of files) if (!ids.includes(id)) problems.push(`${id}.ogg is not in the manifest`)
for (const c of manifest.clips) {
  if (!files.includes(c.id)) { problems.push(`${c.id}.ogg is missing`); continue }
  try {
    const out = JSON.parse(execFileSync('ffprobe', ['-v', 'error', '-of', 'json', '-show_entries', 'stream=codec_name:format=format_name,duration', resolve(dir, `${c.id}.ogg`)], { encoding: 'utf8' }))
    const ms = Math.round(Number(out.format.duration) * 1000)
    if (out.streams.length !== 1 || out.streams[0].codec_name !== 'opus') problems.push(`${c.id}.ogg is not Opus audio`)
    else if (Math.abs(ms - c.durationMs) > 25) problems.push(`${c.id}.ogg lasts ${ms} ms, the manifest says ${c.durationMs}`)
  } catch (e) { problems.push(`${c.id}.ogg cannot be read`) }
}
if (problems.length) { console.error(problems.slice(0, 30).join('\n') + `\n${problems.length} problem(s)`); process.exit(1) }
console.log(`${manifest.clips.length} clips match the manifest`)
