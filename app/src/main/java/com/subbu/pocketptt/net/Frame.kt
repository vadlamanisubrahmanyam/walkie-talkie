package com.subbu.pocketptt.net

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/**
 * One 250 ms block of a transmission. Self-contained, so it can travel over the
 * internet link, the nearby link, or be relayed from one to the other.
 */
class Frame(
    val msgId: String,
    val senderId: String,
    val senderName: String,
    val seq: Int,
    val last: Boolean,
    val audio: ByteArray,
    val ttl: Int = MAX_TTL,
) {
    val key: String get() = "$msgId:$seq"

    fun withTtl(t: Int) = Frame(msgId, senderId, senderName, seq, last, audio, t)

    fun toBytes(): ByteArray {
        val bos = ByteArrayOutputStream(audio.size + 64)
        DataOutputStream(bos).use { o ->
            o.writeByte(MAGIC)
            o.writeByte(ttl)
            o.writeUTF(msgId)
            o.writeUTF(senderId)
            o.writeUTF(senderName)
            o.writeInt(seq)
            o.writeBoolean(last)
            o.writeInt(audio.size)
            o.write(audio)
        }
        return bos.toByteArray()
    }

    companion object {
        private const val MAGIC = 0x50 // 'P', format v1
        const val MAX_TTL = 3 // nearby hops a block may be relayed

        fun fromBytes(bytes: ByteArray): Frame? = runCatching {
            DataInputStream(ByteArrayInputStream(bytes)).use { i ->
                if (i.readUnsignedByte() != MAGIC) return null
                val ttl = i.readUnsignedByte()
                val msgId = i.readUTF()
                val senderId = i.readUTF()
                val senderName = i.readUTF()
                val seq = i.readInt()
                val last = i.readBoolean()
                val len = i.readInt()
                if (len < 0 || len > 64_000) return null
                val audio = ByteArray(len)
                i.readFully(audio)
                Frame(msgId, senderId, senderName, seq, last, audio, ttl)
            }
        }.getOrNull()
    }
}

enum class LinkState { OFF, CONNECTING, ONLINE, ERROR }

data class Peer(val id: String, val name: String, val via: String)
