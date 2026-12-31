package com.yuklive.app.core.license

import java.math.BigInteger
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/** ID HP untuk lisensi, mis. OPL-7K2M-9XQ4-1PRD: 60 bit yang dibuat dari ID HP, tanpa data pribadi. */
object DeviceCode {
    /** Tanpa huruf yang mudah tertukar dengan angka (I, L, O, U). */
    internal const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val LENGTH = 12

    fun of(phoneId: String): String {
        val hash = MessageDigest.getInstance("SHA-256").digest("ophonelive|$phoneId".toByteArray())
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (hash[i].toLong() and 0xFF)
        return format(v ushr 4)
    }

    fun format(value: Long): String {
        val text = CharArray(LENGTH) { i -> ALPHABET[((value ushr (5 * (LENGTH - 1 - i))) and 31).toInt()] }.concatToString()
        return "OPL-" + text.chunked(4).joinToString("-")
    }

    /** @return isinya, atau null kalau bukan ID HP yang benar. Huruf yang tertukar diperbaiki. */
    fun parse(text: String): Long? {
        val raw = text.uppercase().filter { it.isLetterOrDigit() }.removePrefix("OPL")
        if (raw.length != LENGTH) return null
        var v = 0L
        for (c in raw) {
            val i = ALPHABET.indexOf(plain(c))
            if (i < 0) return null
            v = (v shl 5) or i.toLong()
        }
        return v
    }

    internal fun plain(c: Char): Char = when (c) {
        'O' -> '0'
        'I', 'L' -> '1'
        else -> c
    }
}

/** Kode promo yang singkat. Isinya hanya dikenali server. */
object PromoCode {
    private val shape = Regex("[A-Za-z0-9][A-Za-z0-9_-]{2,23}")

    /** @return kodenya tanpa spasi; null = bentuknya bukan kode promo. */
    fun clean(text: String): String? = text.filterNot { it.isWhitespace() }.takeIf(shape::matches)
}

/**
 * Isi kode lisensi: paket, HP yang boleh memakainya, tanggal mulai, dan lamanya. Ditandatangani dengan kunci rahasia
 * milik pengembang, jadi kode tidak bisa dibuat atau diubah dari aplikasi, dan bisa diperiksa tanpa internet.
 *
 * Bentuknya: OPL1- lalu 14 byte isi dan 64 byte tanda tangan ECDSA P-256 (r dan s), semuanya dalam Base32.
 * @param startDay hari sejak 1 Januari 1970
 * @param days 0 = tanpa batas waktu
 * @param voucher tidak terikat HP tertentu: [device] hanya nomor acak, dan server mencatat HP pertama yang menukarkannya.
 */
data class LicenseCode(val plan: Plan, val device: Long, val startDay: Long, val days: Int, val voucher: Boolean = false) {
    /** Hari pertama kodenya tidak berlaku lagi; null = selamanya. */
    val endDay: Long? get() = if (days == 0) null else startDay + days

    fun payload(): ByteArray {
        val since = (startDay - EPOCH_DAY).toInt()
        return ByteArray(PAYLOAD).also { b ->
            b[0] = if (voucher) VOUCHER else VERSION
            b[1] = plan.id.toByte()
            for (i in 0 until 8) b[2 + i] = (device ushr (56 - 8 * i)).toByte()
            b[10] = (since shr 8).toByte()
            b[11] = since.toByte()
            b[12] = (days shr 8).toByte()
            b[13] = days.toByte()
        }
    }

    companion object {
        const val PREFIX = "OPL1"
        private const val VERSION: Byte = 1
        private const val VOUCHER: Byte = 2
        private const val PAYLOAD = 14
        private const val SIGNATURE = 64
        private const val CHARS = ((PAYLOAD + SIGNATURE) * 8 + 4) / 5

        /** 1 Januari 2026. */
        internal const val EPOCH_DAY = 20_454L

        /** Kode boleh ditempel bersama isi pesan WhatsApp-nya; spasi, tanda hubung, dan baris baru diabaikan. */
        fun find(message: String): String? {
            val text = message.uppercase()
            val at = text.indexOf("$PREFIX-").takeIf { it >= 0 } ?: return null
            val body = text.substring(at + PREFIX.length).filter { it.isLetterOrDigit() }.map(DeviceCode::plain).joinToString("")
            return body.take(CHARS).takeIf { it.length == CHARS && it.all { c -> c in DeviceCode.ALPHABET } }
        }

        /** @return isi kode kalau tanda tangannya cocok dengan [key]; null = bukan kode yang sah. */
        fun read(message: String, key: PublicKey): LicenseCode? {
            val bytes = decode(find(message) ?: return null)
            val payload = bytes.copyOfRange(0, PAYLOAD)
            if (!verify(payload, bytes.copyOfRange(PAYLOAD, PAYLOAD + SIGNATURE), key) || payload[0] !in VERSION..VOUCHER) return null
            fun word(i: Int) = (payload[i].toInt() and 0xFF shl 8) or (payload[i + 1].toInt() and 0xFF)
            var device = 0L
            for (i in 0 until 8) device = (device shl 8) or (payload[2 + i].toLong() and 0xFF)
            val plan = Plan.of(payload[1].toInt())?.takeIf { it != Plan.Free } ?: return null
            return LicenseCode(plan, device, EPOCH_DAY + word(10), word(12), payload[0] == VOUCHER)
        }

        fun publicKey(base64: String): PublicKey =
            KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(base64.filterNot { it.isWhitespace() })))

        /** Tulis kode dari isi dan tanda tangannya (dipakai pembuat kode dan pengujian). */
        fun write(payload: ByteArray, signature: ByteArray): String = "$PREFIX-" + encode(payload + signature).chunked(5).joinToString("-")

        private fun verify(payload: ByteArray, signature: ByteArray, key: PublicKey): Boolean = runCatching {
            Signature.getInstance("SHA256withECDSA").run {
                initVerify(key)
                update(payload)
                verify(der(signature))
            }
        }.getOrDefault(false)

        /** Tanda tangan mentah (r lalu s) menjadi bentuk DER yang diminta Java. */
        private fun der(raw: ByteArray): ByteArray {
            fun part(from: Int): ByteArray = BigInteger(1, raw.copyOfRange(from, from + 32)).toByteArray().let { byteArrayOf(2, it.size.toByte()) + it }
            val body = part(0) + part(32)
            return byteArrayOf(0x30, body.size.toByte()) + body
        }

        private fun encode(bytes: ByteArray): String {
            val out = StringBuilder()
            var buffer = 0
            var bits = 0
            for (b in bytes) {
                buffer = (buffer shl 8) or (b.toInt() and 0xFF)
                bits += 8
                while (bits >= 5) {
                    bits -= 5
                    out.append(DeviceCode.ALPHABET[buffer shr bits and 31])
                }
                buffer = buffer and ((1 shl bits) - 1)
            }
            if (bits > 0) out.append(DeviceCode.ALPHABET[buffer shl (5 - bits) and 31])
            return out.toString()
        }

        private fun decode(text: String): ByteArray {
            val out = ByteArray(text.length * 5 / 8)
            var buffer = 0
            var bits = 0
            var n = 0
            for (c in text) {
                buffer = (buffer shl 5) or DeviceCode.ALPHABET.indexOf(c)
                bits += 5
                if (bits >= 8 && n < out.size) {
                    bits -= 8
                    out[n++] = (buffer shr bits).toByte()
                    buffer = buffer and ((1 shl bits) - 1)
                }
            }
            return out
        }
    }
}
