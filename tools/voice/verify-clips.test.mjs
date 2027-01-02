// Tests of verify-clips.mjs: node --test tools/voice/verify-clips.test.mjs
// They use the real phrases.nl.json. A stand-in for ffprobe on PATH reports the duration that a fake clip file contains, so no ffmpeg is needed.
import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { chmodSync, copyFileSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { delimiter, dirname, join } from 'node:path'
import { afterEach, test } from 'node:test'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const phrases = JSON.parse(readFileSync(join(here, 'phrases.nl.json'), 'utf8')).clips
const cleanups = []
afterEach(() => { for (const c of cleanups.splice(0)) c() })

/** A clip folder that matches the real phrase list: every clip file holds its duration in ms, and the manifest says the same. */
function folder() {
  const root = mkdtempSync(join(tmpdir(), 'ergo-verify-test-'))
  cleanups.push(() => rmSync(root, { recursive: true, force: true }))
  const clips = join(root, 'clips')
  const bin = join(root, 'bin')
  mkdirSync(clips); mkdirSync(bin)
  const manifest = { clips: Object.entries(phrases).map(([id, text], i) => ({ id, text, durationMs: 500 + (i % 7) * 100 })) }
  for (const c of manifest.clips) writeFileSync(join(clips, `${c.id}.ogg`), String(c.durationMs))
  writeFileSync(join(clips, 'manifest.json'), JSON.stringify(manifest))
  writeFileSync(join(bin, 'ffprobe'), `#!/bin/sh
for f; do :; done
ms=$(cat "$f")
case "$ms" in ''|*[!0-9]*) echo "not audio" >&2; exit 1;; esac
echo "{\\"streams\\": [{\\"codec_name\\": \\"opus\\"}], \\"format\\": {\\"format_name\\": \\"ogg\\", \\"duration\\": \\"$ms.0e-3\\"}}"
`)
  chmodSync(join(bin, 'ffprobe'), 0o755)
  return { clips, bin, manifest }
}

function run({ clips, bin }) {
  return spawnSync('node', [join(here, 'verify-clips.mjs'), clips], { encoding: 'utf8', env: { ...process.env, PATH: bin + delimiter + process.env.PATH } })
}

test('the real phrase list has the layout the script reads', () => {
  assert.ok(Object.keys(phrases).length > 100)
  assert.equal(typeof Object.values(phrases)[0], 'string')
})

test('a complete folder passes', () => {
  const r = run(folder())
  assert.equal(r.status, 0, r.stderr)
  assert.match(r.stdout, new RegExp(`${Object.keys(phrases).length} clips match the manifest`))
})

test('a missing clip fails', () => {
  const f = folder()
  rmSync(join(f.clips, `${f.manifest.clips[3].id}.ogg`))
  const r = run(f)
  assert.notEqual(r.status, 0)
  assert.match(r.stderr, /is missing/)
})

test('a changed text in the manifest fails', () => {
  const f = folder()
  f.manifest.clips[5].text += ' anders'
  writeFileSync(join(f.clips, 'manifest.json'), JSON.stringify(f.manifest))
  const r = run(f)
  assert.notEqual(r.status, 0)
  assert.match(r.stderr, /the text differs/)
})

test('a wrong duration fails', () => {
  const f = folder()
  writeFileSync(join(f.clips, `${f.manifest.clips[7].id}.ogg`), '99999')
  const r = run(f)
  assert.notEqual(r.status, 0)
  assert.match(r.stderr, /the manifest says/)
})

test('an extra clip and a phrase without a clip fail', () => {
  const f = folder()
  writeFileSync(join(f.clips, 'x_extra.ogg'), '500')
  f.manifest.clips.pop()
  writeFileSync(join(f.clips, 'manifest.json'), JSON.stringify(f.manifest))
  const r = run(f)
  assert.notEqual(r.status, 0)
  assert.match(r.stderr, /is not in the manifest/)
  assert.match(r.stderr, /has no clip in the manifest/)
})

test('--lang en checks against the English phrase list', () => {
  const f = folder()
  const result = spawnSync('node', [join(here, 'verify-clips.mjs'), '--lang', 'en', f.clips], { encoding: 'utf8', env: { ...process.env, PATH: f.bin + delimiter + process.env.PATH } })
  assert.equal(result.status, 1)
  assert.match(result.stderr, /has no clip in the manifest/)
})
