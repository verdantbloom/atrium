package atrium.features.skills

/**
 * CRC-32 (IEEE 802.3, reflected polynomial `0xEDB88320`), as zip files use it. `CRC32.of("123456789")` is
 * `0xCBF43926`.
 */
object Crc32 {
    private val table =
        IntArray(256) { n ->
            var c = n
            repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
            c
        }

    /** The CRC of [data] as an unsigned value. */
    fun of(data: ByteArray): Long {
        var c = -1
        for (b in data) c = table[(c xor b.toInt()) and 0xFF] xor (c ushr 8)
        return (c.inv().toLong() and 0xFFFFFFFFL)
    }
}

/** One file of a zip: its path inside the archive (`/`-separated) and its bytes. */
class ZipEntry(
    val path: String,
    val data: ByteArray,
)

/**
 * A minimal zip writer: every entry **stored** (no compression), names in UTF-8 (general purpose flag bit 11),
 * a central directory and its end record (APPNOTE 6.3.x, no zip64: the skill import takes at most 25 MB). This is
 * what the browser builds from a picked skill folder for `POST /skills/import`.
 */
object ZipWriter {
    private const val LOCAL = 0x04034b50
    private const val CENTRAL = 0x02014b50
    private const val END = 0x06054b50
    private const val VERSION = 20
    private const val UTF8 = 0x0800

    /** 1980-01-01 00:00, the earliest DOS date: the archive doesn't depend on the clock. */
    private const val DOS_DATE = (0 shl 9) or (1 shl 5) or 1
    private const val DOS_TIME = 0

    fun write(entries: List<ZipEntry>): ByteArray {
        require(entries.size <= 0xFFFF) { "too many entries" }
        val names = entries.map { it.path.encodeToByteArray() }
        val crcs = entries.map { Crc32.of(it.data) }
        val localSize = entries.indices.sumOf { 30 + names[it].size + entries[it].data.size }
        val centralSize = names.sumOf { 46 + it.size }
        val out = Buf(localSize + centralSize + 22)
        val offsets = IntArray(entries.size)
        for ((i, e) in entries.withIndex()) {
            offsets[i] = out.pos
            out.u32(LOCAL)
            out.u16(VERSION)
            out.u16(UTF8)
            out.u16(0) // stored
            out.u16(DOS_TIME)
            out.u16(DOS_DATE)
            out.u32(crcs[i].toInt())
            out.u32(e.data.size)
            out.u32(e.data.size)
            out.u16(names[i].size)
            out.u16(0) // extra
            out.bytes(names[i])
            out.bytes(e.data)
        }
        val centralStart = out.pos
        for ((i, e) in entries.withIndex()) {
            out.u32(CENTRAL)
            out.u16(VERSION) // made by
            out.u16(VERSION) // needed
            out.u16(UTF8)
            out.u16(0)
            out.u16(DOS_TIME)
            out.u16(DOS_DATE)
            out.u32(crcs[i].toInt())
            out.u32(e.data.size)
            out.u32(e.data.size)
            out.u16(names[i].size)
            out.u16(0) // extra
            out.u16(0) // comment
            out.u16(0) // disk
            out.u16(0) // internal attributes
            out.u32(0) // external attributes
            out.u32(offsets[i])
            out.bytes(names[i])
        }
        val centralLength = out.pos - centralStart
        out.u32(END)
        out.u16(0)
        out.u16(0)
        out.u16(entries.size)
        out.u16(entries.size)
        out.u32(centralLength)
        out.u32(centralStart)
        out.u16(0)
        return out.data
    }

    private class Buf(
        size: Int,
    ) {
        val data = ByteArray(size)
        var pos = 0

        fun u16(v: Int) {
            data[pos++] = (v and 0xFF).toByte()
            data[pos++] = ((v ushr 8) and 0xFF).toByte()
        }

        fun u32(v: Int) {
            u16(v and 0xFFFF)
            u16((v ushr 16) and 0xFFFF)
        }

        fun bytes(b: ByteArray) {
            b.copyInto(data, pos)
            pos += b.size
        }
    }
}
