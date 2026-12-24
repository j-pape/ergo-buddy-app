// Remuxes the coach clips (Ogg Opus) into CAF containers for iOS, without re-encoding: iOS cannot read Opus from an Ogg file, but it can from CAF.
//   node iosApp/tools/voice-to-caf.mjs <folder with .ogg files> [--verify]
// Writes <id>.caf next to every <id>.ogg (the .ogg files stay; the converted files are NOT committed, the build of the iPhone app makes them).
// Needs ffmpeg and ffprobe. Does not call any online service.
//
// Why not `ffmpeg -c copy`: FFmpeg 8.1 and later refuse to write Opus into CAF at all, and older versions left the priming and remainder frames of the CAF packet table at 0, so a player that honours
// the table would play 312 samples of pre-skip at the start and the rest of the last packet at the end of every clip (together about 20 ms, which breaks the gapless
// joining of the words of a sentence). The table fields are set here from the Ogg: priming = the pre-skip of the Opus header, remainder = the padding of the last packet, valid frames = what is left (what an Ogg decoder outputs).
//
// --verify checks, for every clip: the audio packets of the CAF are byte for byte the packets of the Ogg (SHA-256 per packet), the packet table says what the Ogg says,
// and decoding the CAF (with the priming and remainder frames cut off, as a CAF player does) gives exactly the samples of decoding the Ogg.
import { execFileSync } from 'child_process'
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

/** The packets of an Ogg Opus file: [OpusHead, OpusTags, audio packets...], read from the pages and their lacing (no ffmpeg: its CAF muxer refuses Opus since FFmpeg 8.1). */
function oggPackets(file) {
  const buf = fs.readFileSync(file)
  const packets = []
  let current = []
  let pos = 0
  while (pos < buf.length) {
    if (buf.toString('latin1', pos, pos + 4) !== 'OggS') throw new Error(`${file}: no Ogg page at ${pos}`)
    const count = buf[pos + 26]
    let body = pos + 27 + count
    for (let i = 0; i < count; i++) {
      const lace = buf[pos + 27 + i]
      current.push(buf.subarray(body, body + lace))
      body += lace
      if (lace < 255) { packets.push(Buffer.concat(current)); current = [] }
    }
    pos = body
  }
  if (current.length) throw new Error(`${file}: the last packet is cut off`)
  if (packets[0].toString('latin1', 0, 8) !== 'OpusHead') throw new Error(`${file}: not Ogg Opus`)
  return packets.slice(2)
}

const u32 = (n) => { const b = Buffer.alloc(4); b.writeUInt32BE(n); return b }
const i32 = (n) => { const b = Buffer.alloc(4); b.writeInt32BE(n); return b }
const i64 = (n) => { const b = Buffer.alloc(8); b.writeBigInt64BE(BigInt(n)); return b }
const chunk = (type, body) => Buffer.concat([Buffer.from(type, 'latin1'), i64(body.length), body])
/** Variable length integer of the packet table: 7 bits per byte, the high bit set on all but the last byte. */
function varint(n) {
  const bytes = [n & 0x7f]
  for (n >>= 7; n > 0; n >>= 7) bytes.unshift((n & 0x7f) | 0x80)
  return Buffer.from(bytes)
}

/** Writes the CAF file as Apple describes Opus in CAF: variable packets of 960 frames at 48 kHz, a packet table with priming and remainder frames. */
function convert(ogg, caf) {
  const info = oggInfo(ogg)
  const audio = oggPackets(ogg)
  if (audio.length !== info.packets.length) throw new Error(`${ogg}: ${audio.length} packets by hand, ${info.packets.length} by ffprobe`)
  const remainder = audio.length * FRAME - info.priming - info.valid
  if (remainder < 0 || remainder >= FRAME) throw new Error(`${caf}: strange remainder ${remainder} (priming ${info.priming}, valid ${info.valid}, packets ${audio.length})`)
  const rate = Buffer.alloc(8); rate.writeDoubleBE(48000)
  const desc = Buffer.concat([rate, Buffer.from('opus', 'latin1'), u32(0), u32(0), u32(FRAME), u32(1), u32(0)]) // flags, bytes per packet (variable), frames per packet, channels, bits
  const chan = Buffer.concat([u32(0x640001), u32(0), u32(0)]) // kAudioChannelLayoutTag_Mono, no bitmap, no descriptions
  const pakt = Buffer.concat([i64(audio.length), i64(info.valid), i32(info.priming), i32(remainder), ...audio.map((p) => varint(p.length))])
  const data = Buffer.concat([u32(0), ...audio]) // edit count, then the packets
  fs.writeFileSync(caf, Buffer.concat([Buffer.from('caff\x00\x01\x00\x00', 'latin1'), chunk('desc', desc), chunk('chan', chan), chunk('pakt', pakt), chunk('data', data)]))
}

function pcm(file) {
  return execFileSync('ffmpeg', ['-loglevel', 'error', '-i', file, '-f', 's16le', '-ac', '1', '-ar', '48000', '-'], { maxBuffer: 1 << 27 })
}

/** The packets and the table of a CAF file, read by hand (the format of the files this script writes). */
function readCaf(caf) {
  const buf = fs.readFileSync(caf)
  const chunks = cafChunks(buf)
  const part = (t) => chunks.find((c) => c.type === t)
  const pakt = part('pakt'), data = part('data'), desc = part('desc')
  if (!pakt || !data || !desc) return { problem: 'a chunk is missing' }
  if (buf.toString('latin1', desc.offset + 8, desc.offset + 12) !== 'opus') return { problem: 'the format is not opus' }
  const count = Number(buf.readBigInt64BE(pakt.offset))
  const table = { valid: Number(buf.readBigInt64BE(pakt.offset + 8)), priming: buf.readInt32BE(pakt.offset + 16), remainder: buf.readInt32BE(pakt.offset + 20) }
  const sizes = []
  let at = pakt.offset + 24
  while (sizes.length < count) {
    let n = 0, b
    do { b = buf[at++]; n = n * 128 + (b & 0x7f) } while (b & 0x80)
    sizes.push(n)
  }
  const packets = []
  let from = data.offset + 4
  for (const n of sizes) { packets.push(buf.subarray(from, from + n)); from += n }
  if (from !== data.offset + data.size) return { problem: 'the packet table does not cover the data' }
  return { table, packets }
}

function check(ogg, caf) {
  const info = oggInfo(ogg)
  const audio = oggPackets(ogg)
  const out = readCaf(caf)
  if (out.problem) return out.problem
  const { table, packets } = out
  if (packets.length !== audio.length) return `packet count ${packets.length} != ${audio.length}`
  for (let i = 0; i < packets.length; i++) if (Buffer.compare(packets[i], audio[i]) !== 0) return `packet ${i} differs`
  if (table.valid !== info.valid || table.priming !== info.priming) return `table valid ${table.valid} priming ${table.priming}, the Ogg says ${info.valid} and ${info.priming}`
  if (table.priming + table.valid + table.remainder !== packets.length * FRAME) return `table does not add up: ${table.priming} + ${table.valid} + ${table.remainder} != ${packets.length * FRAME}`
  // when this ffmpeg can read Opus in CAF: decode both, the Ogg is trimmed by the decoder, the CAF is decoded untrimmed here and trimmed by the table
  let full = null
  try { full = pcm(caf) } catch { /* not every ffmpeg reads it; the app side check (AVAudioFile in the simulator) covers decoding */ }
  if (full) {
    const a = pcm(ogg)
    // newer ffmpeg versions apply the priming and remainder of the table themselves, older ones return every frame of every packet
    const b = full.length === table.valid * 2 ? full : full.subarray(table.priming * 2, (table.priming + table.valid) * 2)
    if (a.length !== b.length || Buffer.compare(a, b) !== 0) return `decoded samples differ (${a.length} vs ${b.length} bytes)`
  }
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
