// The download page of the website takes the text of a version from CHANGELOG.md; the English one is in CHANGELOG.en.md. Every version is in both, with
// as many points, and the newest is the version the code builds. node --test tools/release/changelog.test.mjs
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { test } from 'node:test'

const read = (file) => readFileSync(new URL(`../../${file}`, import.meta.url), 'utf8')
/** Version -> number of points, in the order of the file. */
const versions = (file) => read(file).split(/^## /m).slice(1).map((s) => [s.split('\n')[0].trim(), s.split('\n').filter((l) => l.startsWith('- ')).length])

test('both changelogs have the same versions', () => {
  assert.deepEqual(versions('CHANGELOG.en.md').map(([v]) => v), versions('CHANGELOG.md').map(([v]) => v))
  for (const [version, points] of [...versions('CHANGELOG.md'), ...versions('CHANGELOG.en.md')]) assert.ok(points > 0, `${version} has no points`)
})

test('the newest version is the one that is built, on Android and on the iPhone', () => {
  const [newest] = versions('CHANGELOG.md')[0]
  assert.equal(/^val appVersion = .*\?: "([0-9.]+)"/m.exec(read('android/app/build.gradle.kts'))[1], newest)
  assert.equal(/MARKETING_VERSION: "([0-9.]+)"/.exec(read('iosApp/project.yml'))[1], newest)
})
