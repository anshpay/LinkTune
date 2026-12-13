package dev.linktune.app.engine

import dev.linktune.app.engine.DnsPacketCodec.readU16
import dev.linktune.app.engine.DnsPacketCodec.readU32
import dev.linktune.app.engine.DnsPacketCodec.writeU32
import okio.ByteString

/** Only cache complete positive answers. Age all TTLs, leaving EDNS metadata intact. */
internal class DnsCache(private val capacity: Int = 1024, private val clock: () -> Long = System::nanoTime) {
    data class Key(val resolver: String, val queryWithoutId: ByteString)
    private data class Entry(val bytes: ByteArray, val stored: Long, val ttl: Int, val offsets: IntArray)
    private val entries = LinkedHashMap<Key, Entry>(capacity, 0.75f, true)

    @Synchronized
    fun get(key: Key): ByteArray? {
        val entry = entries[key] ?: return null
        val age = (clock() - entry.stored) / 1_000_000_000L
        if (age >= entry.ttl) {
            entries.remove(key)
            return null
        }
        val result = entry.bytes.copyOf()
        for (pos in entry.offsets) writeU32(result, pos, readU32(result, pos) - age.toInt())
        return result
    }

    fun put(key: Key, questionEnd: Int, bytes: ByteArray) {
        if (bytes.size < 12 || readU16(bytes, 2) and 0x020f != 0) return
        val answers = readU16(bytes, 6)
        val records = answers + readU16(bytes, 8) + readU16(bytes, 10)
        if (answers == 0 || records > 128) return
        val offsets = IntArray(records)
        var count = 0
        var ttl = 120
        var pos = questionEnd
        repeat(records) {
            while (true) {
                if (pos >= bytes.size) return
                val length = bytes[pos++].toInt() and 255
                if (length == 0) break
                if (length >= 192) {
                    pos++
                    break
                }
                if (length > 63) return
                pos += length
            }
            if (pos + 10 > bytes.size) return
            if (readU16(bytes, pos) != 41) {
                offsets[count++] = pos + 4
                ttl = minOf(ttl, readU32(bytes, pos + 4))
            }
            pos += 10 + readU16(bytes, pos + 8)
        }
        if (pos != bytes.size || ttl <= 0 || count == 0) return
        synchronized(this) {
            entries[key] = Entry(bytes, clock(), ttl, offsets.copyOf(count))
            if (entries.size > capacity) entries.remove(entries.keys.first())
        }
    }

    companion object {
        fun matches(query: DnsPacketCodec.ParsedDnsPacket, response: ByteArray): Boolean {
            if (response.size !in query.questionEndOffset..4096 ||
                readU16(response, 0) != query.transactionId || response[2].toInt() and 0x80 == 0 ||
                readU16(response, 4) != 1) return false
            for (i in 12 until query.questionEndOffset) if (response[i] != query.dnsPayload[i]) return false
            return true
        }
    }
}
