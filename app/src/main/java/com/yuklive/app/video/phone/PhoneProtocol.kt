package com.yuklive.app.video.phone

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

/** Keadaan kamera di siaran, dikirim ke HP kamera supaya layarnya berubah warna. */
enum class Tally { Off, Preview, Program, Live }

/** Satu pesan antara HP studio dan HP kamera. */
class PhoneMessage(val type: Int, val flags: Int, val ptsUs: Long, val data: ByteArray)

/**
 * Sambungan HP kamera → studio lewat Wi-Fi (TCP). Tiap pesan: jenis, tanda, waktu, panjang, isi.
 * HP kamera menjadi server, studio yang menyambung.
 */
object PhoneProtocol {
    const val SERVICE = "_ophonecam._tcp"
    const val PORT = 8899
    const val MAGIC = 0x4F504331 // "OPC1"
    private const val MAX_SIZE = 8 * 1024 * 1024

    // studio → kamera
    const val HELLO = 1
    const val TALLY = 2
    const val NEED_KEY = 3
    // kamera → studio
    const val WAITING = 10
    const val DENIED = 11
    const val CONFIG = 12
    const val CODEC = 13
    const val FRAME = 14
    // dua arah
    const val PING = 20

    const val FLAG_KEY = 1
    val EMPTY = ByteArray(0)

    fun write(out: DataOutputStream, m: PhoneMessage) {
        out.writeByte(m.type)
        out.writeByte(m.flags)
        out.writeLong(m.ptsUs)
        out.writeInt(m.data.size)
        out.write(m.data)
    }

    fun read(input: DataInputStream): PhoneMessage {
        val type = input.readUnsignedByte()
        val flags = input.readUnsignedByte()
        val pts = input.readLong()
        val size = input.readInt()
        if (size < 0 || size > MAX_SIZE) throw IOException("ukuran pesan tidak wajar: $size")
        val data = if (size == 0) EMPTY else ByteArray(size).also { input.readFully(it) }
        return PhoneMessage(type, flags, pts, data)
    }
}

/**
 * Antrean kirim satu studio. Kalau Wi-Fi tidak sanggup mengikuti, frame lama dibuang semua dan
 * pengiriman dilanjutkan dari keyframe berikutnya, supaya gambar tidak makin lama makin tertinggal.
 */
class FrameQueue(private val capacity: Int = 45) {
    private val lock = Object()
    private val queue = ArrayDeque<PhoneMessage>()
    private var waitKey = true
    private var closed = false

    /** @return false = frame dibuang dan butuh keyframe baru. */
    fun offer(m: PhoneMessage): Boolean = synchronized(lock) {
        if (closed) return true
        if (m.type != PhoneProtocol.FRAME) {
            queue.addLast(m)
            lock.notifyAll()
            return true
        }
        val key = m.flags and PhoneProtocol.FLAG_KEY != 0
        if (waitKey && !key) return true
        var ok = true
        if (queue.count { it.type == PhoneProtocol.FRAME } >= capacity) {
            queue.removeAll { it.type == PhoneProtocol.FRAME }
            if (!key) {
                waitKey = true
                return false
            }
            ok = false
        }
        waitKey = false
        queue.addLast(m)
        lock.notifyAll()
        ok
    }

    /** Pesan berikutnya; null = tidak ada selama [timeoutMs] atau sudah ditutup. */
    fun take(timeoutMs: Long): PhoneMessage? = synchronized(lock) {
        if (queue.isEmpty() && !closed) lock.wait(timeoutMs)
        queue.removeFirstOrNull()
    }

    fun close() = synchronized(lock) {
        closed = true
        queue.clear()
        lock.notifyAll()
    }
}
