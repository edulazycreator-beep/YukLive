package com.yuklive.app.stream

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.system.Os
import android.system.OsConstants
import com.pedro.library.base.recording.RecordController
import com.pedro.library.util.AndroidMuxerRecordController
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileDescriptor
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Perekam pustaka hanya menerima alamat file. [target] diisi untuk menulis langsung ke file yang sudah dibuka. */
class DirectRecordController(private val inner: RecordController = AndroidMuxerRecordController()) : RecordController by inner {
    @Volatile var target: FileDescriptor? = null

    override fun startRecord(path: String, listener: RecordController.Listener?, tracks: RecordController.RecordTracks) {
        val fd = target
        target = null
        if (fd != null) inner.startRecord(fd, listener, tracks) else inner.startRecord(path, listener, tracks)
    }
}

/**
 * Tempat rekaman, klip, dan replay disimpan: Movies/OPhoneLive, atau folder yang dipilih pengguna.
 *
 * Rekaman ditulis langsung ke tempat akhirnya. Dulu ditulis di folder aplikasi lalu disalin setelah selesai: butuh
 * ruang dua kali lipat, dan menyalin rekaman panjang membuat HP panas tepat setelah live.
 */
@Singleton
class RecordingStore @Inject constructor(@ApplicationContext private val context: Context) {
    private val prefs = context.getSharedPreferences("recording", Context.MODE_PRIVATE)
    private val resolver get() = context.contentResolver

    private val _folder = MutableStateFlow(prefs.getString(KEY, null))
    /** Folder pilihan pengguna (alamat pohon dokumen); null = bawaan. */
    val folder: StateFlow<String?> = _folder.asStateFlow()

    /** File rekaman yang sedang ditulis. */
    class Target internal constructor(val file: ParcelFileDescriptor, val uri: Uri, internal val gallery: Boolean)

    /** @return false kalau folder itu tidak bisa ditulisi. */
    fun choose(tree: Uri): Boolean {
        val ok = runCatching {
            resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            // Dicoba betulan: sebagian folder (mis. penyimpanan cloud) tidak bisa dipakai merekam.
            val test = create(tree, "OPhoneLive_tes.mp4") ?: return@runCatching false
            val works = runCatching { resolver.openFileDescriptor(test, "rw")!!.use { Os.lseek(it.fileDescriptor, 0, OsConstants.SEEK_SET) } }.isSuccess
            runCatching { DocumentsContract.deleteDocument(resolver, test) }
            works
        }.getOrDefault(false)
        if (!ok) return false
        set(tree.toString())
        return true
    }

    /** Izin ke folder lama sengaja tidak dilepas: rekaman di sana masih dipakai untuk memotong klip. */
    fun useDefault() = set(null)

    private fun set(value: String?) {
        prefs.edit().putString(KEY, value).apply()
        _folder.value = value
    }

    /** Nama folder seperti yang dikenal pengguna, mis. "Movies/OPhoneLive" atau "Kartu SD/Rekaman". */
    fun label(value: String? = _folder.value): String {
        if (value == null) return DEFAULT
        val id = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(value)) }.getOrNull() ?: return DEFAULT
        val path = id.substringAfter(':', "").trim('/')
        return when {
            id.startsWith("primary:") -> path.ifEmpty { "/" }
            ':' in id -> "SD/$path".trimEnd('/')
            else -> id
        }
    }

    private fun create(tree: Uri, name: String): Uri? {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return DocumentsContract.createDocument(resolver, parent, "video/mp4", name)
    }

    /** Siapkan file baru untuk direkam; null = pakai folder aplikasi seperti biasa. */
    fun open(name: String): Target? = inFolder(name) ?: inGallery(name)

    private fun inFolder(name: String): Target? {
        val tree = _folder.value?.let(Uri::parse) ?: return null
        val uri = runCatching { create(tree, name) }.getOrNull() ?: return null
        val file = runCatching { resolver.openFileDescriptor(uri, "rw") }.getOrNull()
        if (file == null) {
            runCatching { DocumentsContract.deleteDocument(resolver, uri) }
            return null
        }
        return Target(file, uri, gallery = false)
    }

    private fun inGallery(name: String): Target? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, DEFAULT)
            // Belum selesai: galeri belum menampilkannya.
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = runCatching { resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) }.getOrNull() ?: return null
        val file = runCatching { resolver.openFileDescriptor(uri, "rw") }.getOrNull()
        if (file == null) {
            runCatching { resolver.delete(uri, null, null) }
            return null
        }
        return Target(file, uri, gallery = true)
    }

    /** Rekaman selesai: tampilkan di galeri. File kosong dibuang. @return alamatnya, null = tidak ada isinya. */
    fun finish(t: Target): String? {
        val size = runCatching { t.file.statSize }.getOrDefault(-1L)
        runCatching { t.file.close() }
        if (size == 0L) {
            discard(t.uri, t.gallery)
            return null
        }
        if (t.gallery && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) runCatching {
            resolver.update(t.uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        }
        return t.uri.toString()
    }

    /** Batal merekam. */
    fun cancel(t: Target) {
        runCatching { t.file.close() }
        discard(t.uri, t.gallery)
    }

    private fun discard(uri: Uri, gallery: Boolean) = runCatching {
        if (gallery) resolver.delete(uri, null, null) else DocumentsContract.deleteDocument(resolver, uri)
    }

    /** Pindahkan file jadi (klip, replay, rekaman cadangan) ke folder rekaman. @return alamat akhirnya, null = gagal dan file tetap di tempatnya. */
    fun add(file: File): String? {
        val t = open(file.name) ?: return null
        val ok = runCatching { ParcelFileDescriptor.AutoCloseOutputStream(t.file.dup()).use { out -> file.inputStream().use { it.copyTo(out, 256 * 1024) } } }.isSuccess
        if (!ok) {
            cancel(t)
            return null
        }
        return finish(t)?.also { file.delete() }
    }

    companion object {
        private const val KEY = "folder"
        val DEFAULT = "${Environment.DIRECTORY_MOVIES}/OPhoneLive"
    }
}
