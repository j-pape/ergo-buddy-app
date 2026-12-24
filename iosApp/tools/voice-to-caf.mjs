// Remuxes the coach clips (Ogg Opus) into CAF containers for iOS, without re-encoding: iOS cannot read Opus from an Ogg file, but it can from CAF.
//   node iosApp/tools/voice-to-caf.mjs <folder with .ogg files> [--verify]
// Writes <id>.caf next to every <id>.ogg (the .ogg files stay; the converted files are NOT committed, the build of the iPhone app makes them).
// Needs ffmpeg and ffprobe. Does not call any online service.
//
// Why not just `ffmpeg -c copy`: ffmpeg writes the packets unchanged but leaves the priming and remainder frames of the CAF packet table at 0, so a player that honours
// the table would play 312 samples of pre-skip at the start and the rest of the last packet at the end of every clip (together about 20 ms, which breaks the gapless
// joining of the words of a sentence). The table fields are set here from the Ogg: priming = the pre-skip of the Opus header, remainder = the padding of the last packet, valid frames = what is left (what an Ogg decoder outputs).
//
// --verify checks, for every clip: the audio packets of the CAF are byte for byte the packets of the Ogg (SHA-256 per packet), the packet table says what the Ogg says,
// and decoding the CAF (with the priming and remainder frames cut off, as a CAF player does) gives exactly the samples of decoding the Ogg.
import { execFileSync, spawnSync } from 'child_process'
import fs from 'fs'
import path from 'path'

const [dir, flag] = process.argv.slice(2)
if (!dir) { console.error('usage: node voice-to-caf.mjs <folder> [--verify]'); process.exit(64) }
const verify = flag === '--verify'
const FRAME = 960 // Opus packets of 20 ms at 48 kHz

const probe = (file, ...args) => JSON.parse(execFileSync('ffprobe', ['-v', 'error', '-of', 'json', ...args, file], { encoding: 'utf8', maxBuffer: 1 << 26 }))

/**
 * What the Ogg says: the pre-skip (samples to drop at the start, from the Opus header), the packets, and the padding the last packet has at its end (the Ogg
 * cuts the last packet at its end granule position). Valid frames = all frames of the packets minus the pre-skip minus that padding, which is what an Ogg decoder outputs.
 */
function oggInfo(file) {
  const all = probe(file, '-select_streams', 'a:0', '-show_packets', '-show_data_hash', 'sha256', '-show_entries', 'packet=size,duration,data_hash:packet_side_data=skip_samples,discard_padding')
  const sides = (p) => p.side_data_list ?? []
  const skip = Number(sides(all.packets[0]).find((s) => s.skip_samples !== undefined)?.skip_samples ?? 0)
  const padding = Number(sides(all.packets[all.packets.length - 1]).find((s) => s.discard_padding !== undefined)?.discard_padding ?? 0)
  return { priming: skip, packets: all.packets, valid: all.packets.length * FRAME - skip - padding }
}

/** Walks the chunks of a CAF file: [{type, offset (of the chunk body), size}]. */
function cafChunks(buf) {
  const chunks = []
  let pos = 8
  while (pos + 12 <= buf.length) {
    const type = buf.toString('latin1', pos, pos + 4)
    const size = Number(buf.readBigInt64BE(pos + 4))
    chunks.push({ type, offset: pos + 12, size })
    if (size < 0) break
    pos += 12 + size
  }
  return chunks
}

function convert(ogg, caf) {
  const info = oggInfo(ogg)
  const r = spawnSync('ffmpeg', ['-loglevel', 'error', '-y', '-i', ogg, '-c:a', 'copy', '-f', 'caf', caf], { encoding: 'utf8' })
  if (r.status !== 0) throw new Error(`ffmpeg failed for ${ogg}: ${r.stderr}`)
  const buf = fs.readFileSync(caf)
  const pakt = cafChunks(buf).find((c) => c.type === 'pakt')
  if (!pakt) throw new Error(`no packet table in ${caf}`)
  const packets = Number(buf.readBigInt64BE(pakt.offset))
  if (packets !== info.packets.length) throw new Error(`${caf}: ${packets} packets, the Ogg has ${info.packets.length}`)
  const remainder = packets * FRAME - info.priming - info.valid
  if (remainder < 0 || remainder >= FRAME) throw new Error(`${caf}: strange remainder ${remainder} (priming ${info.priming}, valid ${info.valid}, packets ${packets})`)
  buf.writeBigInt64BE(BigInt(info.valid), pakt.offset + 8) // mNumberValidFrames
  buf.writeInt32BE(info.priming, pakt.offset + 16) // mPrimingFrames
  buf.writeInt32BE(remainder, pakt.offset + 20) // mRemainderFrames
  fs.writeFileSync(caf, buf)
}

function pcm(file) {
  return execFileSync('ffmpeg', ['-loglevel', 'error', '-i', file, '-f', 's16le', '-ac', '1', '-ar', '48000', '-'], { maxBuffer: 1 << 27 })
}

function check(ogg, caf) {
  const info = oggInfo(ogg)
  const out = probe(caf, '-select_streams', 'a:0', '-show_packets', '-show_data_hash', 'sha256', '-show_entries', 'packet=size,data_hash').packets
  if (out.length !== info.packets.length) return `packet count ${out.length} != ${info.packets.length}`
  for (let i = 0; i < out.length; i++) if (out[i].size !== info.packets[i].size || out[i].data_hash !== info.packets[i].data_hash) return `packet ${i} differs`
  const buf = fs.readFileSync(caf)
  const pakt = cafChunks(buf).find((c) => c.type === 'pakt')
  const valid = Number(buf.readBigInt64BE(pakt.offset + 8)), priming = buf.readInt32BE(pakt.offset + 16), remainder = buf.readInt32BE(pakt.offset + 20)
  if (valid !== info.valid || priming !== info.priming) return `table valid ${valid} priming ${priming}, the Ogg says ${info.valid} and ${info.priming}`
  if (priming + valid + remainder !== out.length * FRAME) return `table does not add up: ${priming} + ${valid} + ${remainder} != ${out.length * FRAME}`
  // decode both: the Ogg is trimmed by the decoder, the CAF is decoded untrimmed here and trimmed by the table
  const a = pcm(ogg)
  const full = pcm(caf)
  const b = full.subarray(priming * 2, (priming + valid) * 2)
  if (a.length !== b.length || Buffer.compare(a, b) !== 0) return `decoded samples differ (${a.length} vs ${b.length} bytes)`
  return null
}

const oggs = fs.readdirSync(dir).filter((f) => f.endsWith('.ogg')).sort()
let bad = 0
for (const f of oggs) {
  const ogg = path.join(dir, f), caf = ogg.replace(/\.ogg$/, '.caf')
  if (!verify) convert(ogg, caf)
  const problem = check(ogg, caf)
  if (problem) { bad++; console.error(`${f}: ${problem}`) }
}
console.log(`${oggs.length} clips ${verify ? 'checked' : 'converted and checked'}, ${bad} with a problem`)
process.exit(bad ? 1 : 0)
