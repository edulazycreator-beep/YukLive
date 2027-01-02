package com.yuklive.app.audio

import com.yuklive.app.core.device.UsbKind
import com.yuklive.app.core.device.UsbGearMonitor
import com.yuklive.app.core.device.UsbGear
import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import com.pedro.common.TimeUtils
import com.pedro.encoder.Frame
import com.pedro.encoder.input.audio.GetMicrophoneData
import com.pedro.encoder.input.sources.audio.AudioSource
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.CopyOnWriteArrayList
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class AudioChannel { Mic, Usb, Network, Music, Sfx, Screen, Call }

data class ChannelState(
    val gain: Float = 1f,
    val muted: Boolean = false,
    val active: Boolean = false,
    /** Pan stereo: -1 kiri, 0 tengah, 1 kanan. */
    val pan: Float = 0f,
    /** Delay sinkron audio-video (ms). */
    val delayMs: Int = 0,
    /** EQ 3 pita (dB, -12..12). */
    val eqLow: Float = 0f,
    val eqMid: Float = 0f,
    val eqHigh: Float = 0f,
)

/** Jenis masukan suara yang dipahami pengguna; nama teknis perangkatnya tidak ditampilkan. */
enum class InputKind { Phone, Headset, Capture, Usb, Bluetooth }

/** @param name nama dari Android, hanya untuk mengenali perangkatnya lagi setelah dicolok ulang. */
data class InputDevice(val id: Int, val name: String, val kind: InputKind)

/** Mikrofon HP cukup satu: Android menyebut mikrofon bawah dan belakang sebagai dua perangkat dengan nama yang sama. */
internal fun List<InputDevice>.onePhoneMic(): List<InputDevice> {
    val first = firstOrNull { it.kind == InputKind.Phone }
    return listOfNotNull(first) + filter { it.kind != InputKind.Phone }
}

val InputDevice.isUsb: Boolean get() = kind == InputKind.Usb || kind == InputKind.Capture

/** Nama asli perangkat USB. Android menambahkan "USB-Audio - " di depannya. */
val InputDevice.original: String get() = name.removePrefix("USB-Audio - ").trim().ifEmpty { name }

/** Huruf dan angkanya saja, supaya beda spasi atau tanda baca tidak membuat nama yang sama terlihat berbeda. */
private fun String.plain() = lowercase().filter(Char::isLetterOrDigit)

/** Nama suara dari Android dan nama perangkat USB-nya sama. Salah satunya bisa terpotong. */
private fun sameGear(audio: String, usb: String): Boolean {
    val a = audio.plain()
    val b = usb.plain()
    return minOf(a.length, b.length) >= 3 && (a in b || b in a)
}

private val CaptureWords = listOf("hdmi", "capture", "video", "camlink", "uvc")

/**
 * Suara USB ini dari capture card atau dari soundcard/mikrofon. Android tidak memberi tahu, jadi dicocokkan dengan
 * daftar perangkat USB: yang juga mengirim gambar = capture card. Kalau namanya tidak cocok dengan satu pun,
 * dilihat dari sisa perangkat yang tercolok.
 */
internal fun usbSoundKind(name: String, gear: List<UsbGear>): InputKind {
    val sound = gear.filter { it.kind == UsbKind.Capture || it.kind == UsbKind.Audio }
    val match = sound.filter { sameGear(name, it.name) }.maxByOrNull { it.name.plain().length }
    return when {
        match != null -> if (match.kind == UsbKind.Capture) InputKind.Capture else InputKind.Usb
        CaptureWords.any { it in name.plain() } -> InputKind.Capture
        sound.isNotEmpty() && sound.all { it.kind == UsbKind.Capture } -> InputKind.Capture
        else -> InputKind.Usb
    }
}

/** Perangkat USB bersuara yang sudah tercolok tetapi belum dijadikan masukan suara oleh Android. */
internal fun missingSound(gear: List<UsbGear>, inputs: List<InputDevice>): List<UsbGear> {
    val usb = inputs.filter { it.isUsb }
    val sound = gear.filter { it.mic }
    // Nama yang tidak cocok bisa saja hanya disebut lain, jadi jumlahnya ikut dihitung.
    return sound.filter { g -> usb.none { sameGear(it.original, g.name) } }.take((sound.size - usb.size).coerceAtLeast(0))
}

/** Otomatis dengan soundcard dan capture card sekaligus: soundcard menjadi mikrofonnya, kanal USB untuk capture card. */
private fun MixerState.autoCard(): InputDevice? =
    if (usbAudioEnabled && inputDevices.none { it.id == micDeviceId } && inputDevices.any { it.kind == InputKind.Capture }) {
        inputDevices.firstOrNull { it.kind == InputKind.Usb }
    } else null

/** Masukan yang dibaca kanal Mikrofon. Otomatis dengan soundcard saja: soundcard punya kanal sendiri, mikrofonnya tetap milik HP. */
internal fun MixerState.micInUse(): InputDevice? = inputDevices.firstOrNull { it.id == micDeviceId } ?: autoCard()
    ?: (if (usbInUse() == null) inputDevices.firstOrNull { it.kind == InputKind.Headset } else null)
    ?: inputDevices.firstOrNull { it.kind == InputKind.Phone } ?: inputDevices.firstOrNull()

/** Perangkat USB yang dibaca kanal USB; capture card didahulukan. */
internal fun MixerState.usbInUse(): InputDevice? {
    if (!usbAudioEnabled) return null
    val mic = autoCard()?.id ?: micDeviceId
    val free = inputDevices.filter { it.isUsb && it.id != mic }
    return free.firstOrNull { it.kind == InputKind.Capture } ?: free.firstOrNull()
}

/** Nomor urut untuk yang namanya sama, mis. dua soundcard kembar; 0 = tidak perlu nomor. */
internal fun List<InputDevice>.numberOf(d: InputDevice): Int {
    val same = filter { it.kind == d.kind && (!d.isUsb || it.original == d.original) }
    return if (same.size < 2) 0 else same.indexOfFirst { it.id == d.id } + 1
}

data class MixerState(
    val channels: Map<AudioChannel, ChannelState> = AudioChannel.entries.associateWith { ChannelState() },
    val masterMuted: Boolean = false,
    val micDeviceId: Int = 0,
    val usbAudioEnabled: Boolean = true,
    val inputDevices: List<InputDevice> = emptyList(),
    /** Tercolok dan bisa mengirim suara, tetapi belum dibuka oleh Android. */
    val missingUsb: List<UsbGear> = emptyList(),
    val micError: Boolean = false,
    /** Peredam noise bawaan HP pada mic (kalau didukung). */
    val noiseSuppression: Boolean = false,
    val noiseSuppressionAvailable: Boolean = NoiseSuppressor.isAvailable(),
    /** Peredam bising AI pada mic. Menggantikan yang bawaan HP. */
    val noiseAi: Boolean = false,
    /** Limiter: mencegah suara pecah saat terlalu keras. */
    val limiter: Boolean = true,
    /** Musik otomatis mengecil saat ada suara di mic. */
    val ducking: Boolean = true,
    /** Sedang ducking (untuk indikator UI). */
    val ducked: Boolean = false,
    /** Dengar hasil mix lewat headset. */
    val monitor: Boolean = false,
    /** Kompresor mic: meratakan suara pelan & keras. */
    val compressor: Boolean = false,
    val compThresholdDb: Float = -20f,
    val compRatio: Float = 3f,
    /** Pengurangan gain kompresor saat ini (dB, untuk indikator). */
    val compReductionDb: Float = 0f,
    /** Efek reverb mic (0 = mati .. 1). */
    val micReverb: Float = 0f,
)

/** Penerima PCM hasil mix (untuk speech-to-text). */
fun interface PcmListener {
    fun onPcm(samples: ShortArray, length: Int, sampleRate: Int, channels: Int)
}

/**
 * Mixer audio sederhana sekaligus AudioSource untuk RootEncoder.
 *
 * - Mic (internal / headset / USB) dibaca langsung dan menjadi "jam" (20 ms per frame).
 * - Audio capture card USB dibaca di thread terpisah ke ring buffer.
 * - Audio file, halaman web, NDI, dan Wi-Fi masuk lewat [openMediaInput], satu jalur per input.
 * Setiap kanal punya gain, mute, dan meter level. Hasil mix dikirim ke encoder
 * dan ke [PcmListener] (subtitle live memakai audio yang benar-benar distream).
 */
@Singleton
class AudioMixer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val usbGear: UsbGearMonitor,
) : AudioSource() {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val prefs = context.getSharedPreferences("mixer", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(MixerPrefs.load(prefs))
    val state: StateFlow<MixerState> = _state.asStateFlow()

    private val pcmListeners = CopyOnWriteArrayList<PcmListener>()

    @Volatile private var encoderCallback: GetMicrophoneData? = null
    /** Encoder tambahan (output vertikal, rekaman bersih) menerima audio yang sama. */
    val extraOutputs = CopyOnWriteArrayList<GetMicrophoneData>()
    @Volatile private var monitors = 0
    @Volatile private var loopRunning = false
    private var loopThread: Thread? = null
    private var usbThread: Thread? = null

    // Format kerja mixer (diset lewat create()).
    private var workRate = 48_000
    private var workChannels = 2

    private val usbRing = PcmRing(48_000 * 2)
    private val musicRing = PcmRing(48_000 * 2)
    private val sfxRing = PcmRing(48_000 * 2)

    /** Suara file video & stinger: jalur sendiri per pemutar, supaya tidak berebut dengan musik latar. */
    private val mediaInputs = CopyOnWriteArrayList<MediaInput>()
    private val screenRing = PcmRing(48_000 * 2)
    @Volatile private var captureThread: Thread? = null

    init {
        refreshDevices()
        // Colokan soundcard, headset, dan capture card langsung terlihat, juga saat dicabut.
        audioManager.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = devicesChanged()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = devicesChanged()
        }, Handler(Looper.getMainLooper()))
    }

    /** Nama mikrofon pilihan pengguna. Id-nya berganti setiap kali dicolok, jadi dikenali lagi dari namanya. */
    private var micName: String? = prefs.getString("micName", null)
    @Volatile private var micChanged = false

    private fun devicesChanged() {
        val before = _state.value.micInUse()?.id
        refreshDevices()
        val back = micName?.let { name -> _state.value.inputDevices.firstOrNull { it.name == name } }
        if (_state.value.micDeviceId == 0 && back != null) _state.update { it.copy(micDeviceId = back.id) }
        if (resting) return
        val s = _state.value
        if (s.micInUse()?.id != before || (s.micDeviceId == 0 && (usbInputDevice()?.id ?: 0) != usbReading)) micChanged = true
        syncUsbReader()
    }

    // Kabar colokan dari Android bisa datang sebelum daftar USB-nya siap, atau tidak datang sama sekali.
    // Selama mixer menyala, daftarnya diperiksa sendiri.
    private val watch = object : Runnable {
        override fun run() {
            if (!loopRunning) return
            devicesChanged()
            lookForMissing()
            main.postDelayed(this, WATCH_MS)
        }
    }

    /** Berapa kali pemeriksaan perangkat USB ini (id) belum muncul sebagai masukan suara. */
    private val waited = HashMap<Int, Int>()

    /** Mikrofon dan audio USB sedang dilepas sebentar. */
    @Volatile private var resting = false

    /**
     * Sebagian HP gagal membuka soundcard baru selama aplikasi masih merekam dari perangkat lain, sehingga baru muncul
     * setelah aplikasi ditutup. Karena itu semua masukan dilepas sebentar, satu kali per colokan, tidak saat siaran atau rekaman.
     */
    private fun lookForMissing() {
        val missing = missingSound(usbGear.now(), _state.value.inputDevices)
        waited.keys.retainAll(missing.map { it.id }.toSet())
        missing.forEach { waited.merge(it.id, 1, Int::plus) }
        val shown = missing.filter { waited.getValue(it.id) > MISSING_AFTER }
        _state.update { it.copy(missingUsb = shown) }
        if (!resting && encoderCallback == null && extraOutputs.isEmpty() && missing.any { waited[it.id] == REST_AT }) {
            resting = true
            usbReading = 0
            main.postDelayed({
                resting = false
                micChanged = true
                devicesChanged()
            }, REST_MS)
        }
    }

    // ---------------------------------------------------------------- AudioSource

    override fun create(sampleRate: Int, isStereo: Boolean, echoCanceler: Boolean, noiseSuppressor: Boolean): Boolean {
        val wasRunning = loopRunning
        if (wasRunning) stopLoop()
        workRate = sampleRate
        workChannels = if (isStereo) 2 else 1
        if (wasRunning) startLoop()
        return true
    }

    override fun start(getMicrophoneData: GetMicrophoneData) {
        this.getMicrophoneData = getMicrophoneData
        encoderCallback = getMicrophoneData
        ensureLoop()
    }

    override fun stop() {
        encoderCallback = null
        this.getMicrophoneData = null
        ensureLoop()
    }

    override fun isRunning(): Boolean = encoderCallback != null && loopRunning

    override fun release() {
        // Mixer dipakai ulang sepanjang umur aplikasi.
    }

    // ---------------------------------------------------------------- Kontrol

    private val saveTask = Runnable { MixerPrefs.save(prefs, _state.value) }

    /** Simpan setelan setelah slider berhenti digeser. */
    private fun saveSoon() {
        main.removeCallbacks(saveTask)
        main.postDelayed(saveTask, 500)
    }

    /** Jalur suara satu sumber (file, stinger, NDI), terdengar di kanal [channel]. Tutup dengan [MediaInput.close]. */
    inner class MediaInput internal constructor(internal val channel: AudioChannel) {
        internal val ring = PcmRing(48_000 * 2)

        /** Volume input ini saja (0..2), sebelum volume kanalnya. */
        @Volatile var gain: Float = 1f

        /** Suara siaran tanpa suara input ini sendiri (sampel, panjang, rate, kanal): dikirim balik ke tamu telepon. */
        @Volatile var onReturn: ((ShortArray, Int, Int, Int) -> Unit)? = null

        /** Sumbangan input ini di potongan 20 ms yang sedang diproses. */
        internal var part = ShortArray(0)
        internal var partSize = 0

        fun push(samples: ShortArray, length: Int, sampleRate: Int, channels: Int) {
            if (!loopRunning) return
            ring.write(PcmUtils.convert(samples, length, sampleRate, channels, workRate, workChannels))
            markActive(channel, true)
        }

        fun clear() = ring.clear()

        fun close() {
            mediaInputs.remove(this)
            ring.clear()
            if ((channel == AudioChannel.Network || channel == AudioChannel.Call) && mediaInputs.none { it.channel == channel }) markActive(channel, false)
        }
    }

    fun openMediaInput(channel: AudioChannel = AudioChannel.Music): MediaInput =
        MediaInput(channel).also { mediaInputs.add(it) }

    /** Menyalakan mixer tanpa stream (untuk meter VU & subtitle). Pasangkan dengan [releaseMonitor]. */
    @Synchronized
    fun acquireMonitor() {
        monitors++
        ensureLoop()
    }

    @Synchronized
    fun releaseMonitor() {
        monitors = max(0, monitors - 1)
        ensureLoop()
    }

    fun addPcmListener(listener: PcmListener) = pcmListeners.add(listener)
    fun removePcmListener(listener: PcmListener) = pcmListeners.remove(listener)

    fun setGain(channel: AudioChannel, gain: Float) {
        updateChannel(channel) { it.copy(gain = gain.coerceIn(0f, 2f)) }
        saveSoon()
    }
    fun setPan(channel: AudioChannel, pan: Float) {
        updateChannel(channel) { it.copy(pan = pan.coerceIn(-1f, 1f)) }
        saveSoon()
    }
    fun setCompressor(on: Boolean) {
        _state.update { it.copy(compressor = on, compReductionDb = 0f) }
        saveSoon()
    }
    fun setCompThreshold(db: Float) {
        _state.update { it.copy(compThresholdDb = db.coerceIn(-40f, 0f)) }
        saveSoon()
    }
    fun setCompRatio(r: Float) {
        _state.update { it.copy(compRatio = r.coerceIn(1f, 10f)) }
        saveSoon()
    }
    fun setDelay(channel: AudioChannel, ms: Int) {
        updateChannel(channel) { it.copy(delayMs = ms.coerceIn(0, 900)) }
        saveSoon()
    }
    fun setEq(channel: AudioChannel, low: Float, mid: Float, high: Float) {
        updateChannel(channel) {
            it.copy(eqLow = low.coerceIn(-12f, 12f), eqMid = mid.coerceIn(-12f, 12f), eqHigh = high.coerceIn(-12f, 12f))
        }
        saveSoon()
    }
    fun setMicReverb(v: Float) {
        _state.update { it.copy(micReverb = v.coerceIn(0f, 1f)) }
        saveSoon()
    }
    fun setMuted(channel: AudioChannel, muted: Boolean) = updateChannel(channel) { it.copy(muted = muted) }
    fun setMasterMuted(muted: Boolean) = _state.update { it.copy(masterMuted = muted) }

    fun setUsbAudioEnabled(enabled: Boolean) {
        _state.update { it.copy(usbAudioEnabled = enabled) }
        saveSoon()
        restartIfRunning()
    }

    fun selectMicDevice(id: Int) {
        micName = _state.value.inputDevices.firstOrNull { it.id == id }?.name
        prefs.edit().putString("micName", micName).apply()
        _state.update { it.copy(micDeviceId = id) }
        micChanged = true
        syncUsbReader()
    }

    fun refreshDevices() {
        val gear = usbGear.now()
        val devices = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .filter {
                it.type in setOf(
                    AudioDeviceInfo.TYPE_BUILTIN_MIC,
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_USB_DEVICE,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                )
            }
            .distinctBy { it.id }
            .map {
                val kind = kindOf(it, gear)
                InputDevice(it.id, it.productName?.toString().orEmpty().ifBlank { kind.name }, kind)
            }
            .onePhoneMic()
        _state.update { s ->
            val micStillThere = s.micDeviceId == 0 || devices.any { it.id == s.micDeviceId }
            s.copy(inputDevices = devices, micDeviceId = if (micStillThere) s.micDeviceId else 0)
        }
    }

    /** PCM musik latar (dari [MusicPlayer]). */
    fun pushMusicPcm(samples: ShortArray, length: Int, sampleRate: Int, channels: Int) {
        if (!loopRunning) return
        musicRing.write(PcmUtils.convert(samples, length, sampleRate, channels, workRate, workChannels))
        markActive(AudioChannel.Music, true)
    }

    /** PCM efek suara (soundboard). */
    fun pushSfxPcm(samples: ShortArray, length: Int, sampleRate: Int, channels: Int) {
        if (!loopRunning) return
        sfxRing.write(PcmUtils.convert(samples, length, sampleRate, channels, workRate, workChannels))
        markActive(AudioChannel.Sfx, true)
    }

    /** Suara internal HP (game, video) lewat izin rekam layar — Android 10+. */
    @SuppressLint("MissingPermission")
    fun startPlaybackCapture(projection: MediaProjection) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || captureThread != null) return
        val t = Thread({
            val config = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                // Suara aplikasi ini sendiri (monitor headset) jangan ikut terekam: jadi gema.
                .excludeUid(Process.myUid())
                .build()
            val rate = 48_000
            val mask = AudioFormat.CHANNEL_IN_STEREO
            val min = AudioRecord.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
            val rec = runCatching {
                AudioRecord.Builder()
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(max(min, 9600) * 2)
                    .setAudioPlaybackCaptureConfig(config)
                    .build()
            }.getOrNull() ?: return@Thread
            val buf = ShortArray(1920)
            runCatching { rec.startRecording() }
            try {
                while (!Thread.currentThread().isInterrupted) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0 && loopRunning) {
                        screenRing.write(PcmUtils.convert(buf, n, rate, 2, workRate, workChannels))
                        markActive(AudioChannel.Screen, true)
                    } else if (n <= 0) Thread.sleep(10)
                }
            } catch (_: InterruptedException) {
            } finally {
                runCatching { rec.stop() }
                rec.release()
                screenRing.clear()
                markActive(AudioChannel.Screen, false)
            }
        }, "ScreenAudio")
        captureThread = t
        t.start()
    }

    fun stopPlaybackCapture() {
        captureThread?.interrupt()
        captureThread = null
    }

    fun clearSfxAudio() {
        sfxRing.clear()
        markActive(AudioChannel.Sfx, false)
    }

    /** Ada headset / earphone (kabel, USB, Bluetooth) — monitor lewat speaker HP akan feedback. */
    fun hasHeadset(): Boolean = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type in setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
        )
    }

    /** @return false kalau tidak ada headset (monitor tidak dinyalakan). */
    fun setMonitor(on: Boolean): Boolean {
        if (on && !hasHeadset()) return false
        _state.update { it.copy(monitor = on) }
        return true
    }

    fun clearMusicAudio() {
        musicRing.clear()
        markActive(AudioChannel.Music, false)
    }

    /** @param ai peredam bising AI; menggantikan yang bawaan HP. */
    fun setNoiseMode(native: Boolean, ai: Boolean) {
        val before = _state.value.noiseSuppression
        _state.update { it.copy(noiseAi = ai, noiseSuppression = native && !ai) }
        saveSoon()
        // Yang bawaan HP melekat ke perekam, jadi perlu dibuka ulang. Yang AI bisa langsung berganti.
        if (_state.value.noiseSuppression != before) restartIfRunning()
    }

    val noiseAiAvailable: Boolean get() = RnNoise.available

    /** Minta mixer memantau ada tidaknya orang bicara (untuk pindah scene otomatis). */
    @Volatile var watchVoice = false

    /** Ada yang bicara di mic. Mic yang dibisukan dianggap diam. */
    @Volatile var speaking = false
        private set

    fun setLimiter(on: Boolean) {
        _state.update { it.copy(limiter = on) }
        saveSoon()
    }
    fun setDucking(on: Boolean) {
        _state.update { it.copy(ducking = on) }
        saveSoon()
    }

    // ---------------------------------------------------------------- Loop

    @Synchronized
    private fun ensureLoop() {
        val shouldRun = encoderCallback != null || monitors > 0
        if (shouldRun && !loopRunning) startLoop()
        if (!shouldRun && loopRunning) stopLoop()
    }

    @Synchronized
    private fun restartIfRunning() {
        if (loopRunning) {
            stopLoop()
            startLoop()
        }
    }

    private fun startLoop() {
        loopRunning = true
        main.removeCallbacks(watch)
        main.post(watch)
        usbRing.clear()
        musicRing.clear()
        sfxRing.clear()
        screenRing.clear()
        mediaInputs.forEach { it.clear() }
        loopThread = Thread({ mixLoop() }, "YukLive-AudioMixer").apply { start() }
        startUsbReader()
    }

    private fun stopLoop() {
        loopRunning = false
        loopThread?.join(500)
        loopThread = null
        usbThread?.join(500)
        usbThread = null
        AudioChannel.entries.forEach { markActive(it, false) }
    }

    private fun usbInputDevice(): AudioDeviceInfo? = _state.value.usbInUse()?.let { d ->
        audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.id == d.id }
    }

    @SuppressLint("MissingPermission")
    private fun createRecord(device: AudioDeviceInfo?): AudioRecord? {
        val channelMask = if (workChannels == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val minBuf = AudioRecord.getMinBufferSize(workRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return null
        return runCatching {
            val record = AudioRecord(
                MediaRecorder.AudioSource.CAMCORDER,
                workRate,
                channelMask,
                AudioFormat.ENCODING_PCM_16BIT,
                max(minBuf * 4, frameSamples() * 2 * 4),
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release(); null
            } else {
                device?.let { record.setPreferredDevice(it) }
                record
            }
        }.getOrNull()
    }

    private fun createMonitorTrack(): AudioTrack? = runCatching {
        val mask = if (workChannels == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val min = AudioTrack.getMinBufferSize(workRate, mask, AudioFormat.ENCODING_PCM_16BIT)
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(AudioFormat.Builder().setSampleRate(workRate).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(max(min, frameSamples() * 2 * 6))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also { it.play() }
    }.getOrNull()

    private fun frameSamples(): Int = workRate / 50 * workChannels // 20 ms

    /** Perangkat yang sedang dibaca [usbThread]; 0 = tidak ada. */
    @Volatile private var usbReading = 0

    /** Suara USB mengikuti yang tercolok sekarang, tanpa menghentikan mixer. */
    @Synchronized
    private fun syncUsbReader() {
        if (!loopRunning || resting) return
        val id = usbInputDevice()?.id ?: 0
        if (id == usbReading && (id == 0 || usbThread?.isAlive == true)) return
        usbReading = 0
        startUsbReader()
    }

    private fun startUsbReader() {
        usbReading = 0
        if (resting) return
        val device = usbInputDevice() ?: return
        usbReading = device.id
        usbThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val record = createRecord(device) ?: return@Thread
            val buf = ShortArray(frameSamples())
            runCatching { record.startRecording() }
            markActive(AudioChannel.Usb, true)
            while (loopRunning && usbReading == device.id) {
                val n = record.read(buf, 0, buf.size)
                if (n > 0) usbRing.write(buf, n) else if (n < 0) break
            }
            runCatching { record.stop() }
            record.release()
            if (usbReading == 0 || usbReading == device.id) markActive(AudioChannel.Usb, false)
        }, "YukLive-UsbAudio").apply { start() }
    }

    private fun mixLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val samples = frameSamples()
        val micBuf = ShortArray(samples)
        val usbBuf = ShortArray(samples)
        val netBuf = ShortArray(samples)
        val musicBuf = ShortArray(samples)
        val sfxBuf = ShortArray(samples)
        val mediaBuf = ShortArray(samples)
        val screenBuf = ShortArray(samples)
        val callBuf = ShortArray(samples)
        var monitorTrack: AudioTrack? = null
        val out = ShortArray(samples)
        val mixed = FloatArray(samples)
        var limiterGain = 1f
        var compGainDb = 0f
        var lastReduction = 0f
        var duckGain = 1f
        var duckHold = 0

        var mic: AudioRecord? = null
        var ns: NoiseSuppressor? = null
        /** Potongan 20 ms berturut-turut tanpa suara dari mic. */
        var micMisses = 0

        fun closeMic() {
            runCatching { ns?.release() }
            ns = null
            mic?.let {
                runCatching { it.stop() }
                it.release()
            }
            mic = null
        }

        fun openMic() {
            closeMic()
            micMisses = 0
            val st = _state.value
            val inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            // Android memindahkan mikrofon otomatis ke soundcard yang dicolok. Suaranya sudah punya kanal USB sendiri,
            // jadi kanal Mikrofon tetap memakai mikrofon HP supaya tidak terdengar dobel.
            val use = st.micInUse()
            val device = when {
                st.micDeviceId != 0 || use?.isUsb == true -> inputs.firstOrNull { it.id == use?.id }
                usbInputDevice() != null -> inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
                else -> null
            }
            val record = createRecord(device)
            if (record != null) {
                if (st.noiseSuppression && !st.noiseAi && NoiseSuppressor.isAvailable()) {
                    ns = runCatching { NoiseSuppressor.create(record.audioSessionId)?.apply { enabled = true } }.getOrNull()
                }
                runCatching { record.startRecording() }
            }
            mic = record
            _state.update { it.copy(micError = record == null) }
            markActive(AudioChannel.Mic, record != null)
        }
        openMic()

        // Efek per kanal: delay (sinkron A/V) & EQ; reverb khusus mic.
        val bufs = arrayOf(micBuf, usbBuf, netBuf, musicBuf, sfxBuf, screenBuf, callBuf)
        // Kanal yang sudah lama sunyi dilewati: efek dan campurannya tidak dihitung sama sekali.
        val kinds = AudioChannel.entries
        val heard = BooleanArray(bufs.size)
        val quiet = IntArray(bufs.size)
        val gains = FloatArray(bufs.size)
        val delays = Array(bufs.size) { DelayLine(workRate * workChannels + samples) }
        val eqs = Array(bufs.size) { ChannelEq(workRate, workChannels) }
        val reverb = SimpleReverb(workRate)

        // Peredam bising AI; juga dipakai untuk mengenali suara orang.
        var remover: NoiseRemover? = null
        val aiAvailable = RnNoise.available
        var talkHold = 0

        var levelCounter = 0
        val peaks = FloatArray(AudioChannel.entries.size)
        var nextTick = SystemClock.elapsedRealtime()

        while (loopRunning) {
            // 1. Mic menjadi jam. Kalau mic gagal, pakai timer 20 ms.
            val record = mic
            if (record != null) {
                var read = 0
                while (read < samples && loopRunning) {
                    val n = record.read(micBuf, read, samples - read)
                    if (n <= 0) break
                    read += n
                }
                for (i in read until samples) micBuf[i] = 0
                // Mic sedang dipakai aplikasi lain / error: jaga tempo 20 ms supaya tidak memutar CPU.
                if (read == 0) Thread.sleep(20) else micMisses = 0
                nextTick = SystemClock.elapsedRealtime()
            } else {
                nextTick += 20
                val sleep = nextTick - SystemClock.elapsedRealtime()
                if (sleep > 0) Thread.sleep(sleep)
                micBuf.fill(0)
            }
            // Mic yang mati di tengah jalan (dicabut, direbut aplikasi lain, layanan suara HP mulai ulang) dibuka lagi.
            if (resting) {
                if (mic != null) closeMic()
                micMisses = 0
            } else if (micChanged || ++micMisses > MIC_RETRY) {
                micChanged = false
                openMic()
            }
            heard.fill(false)
            heard[AudioChannel.Mic.ordinal] = mic != null
            heard[AudioChannel.Usb.ordinal] = usbRing.read(usbBuf, samples) > 0
            netBuf.fill(0)
            heard[AudioChannel.Music.ordinal] = musicRing.read(musicBuf, samples) > 0
            callBuf.fill(0)
            for (input in mediaInputs) {
                val n = input.ring.read(mediaBuf, samples)
                val bus = when (input.channel) {
                    AudioChannel.Network -> netBuf
                    AudioChannel.Call -> callBuf
                    else -> musicBuf
                }
                val g = input.gain
                if (n > 0) heard[(if (bus === musicBuf) AudioChannel.Music else input.channel).ordinal] = true
                if (input.onReturn != null) {
                    if (input.part.size < samples) input.part = ShortArray(samples)
                    input.partSize = if (g > 0f) n else 0
                    for (i in 0 until input.partSize) input.part[i] = PcmUtils.clamp((mediaBuf[i] * g).toInt())
                }
                if (g == 1f) for (i in 0 until n) bus[i] = PcmUtils.clamp(bus[i] + mediaBuf[i])
                else if (g > 0f) for (i in 0 until n) bus[i] = PcmUtils.clamp(bus[i] + (mediaBuf[i] * g).toInt())
            }
            heard[AudioChannel.Sfx.ordinal] = sfxRing.read(sfxBuf, samples) > 0
            heard[AudioChannel.Screen.ordinal] = screenRing.read(screenBuf, samples) > 0

            // 2. Efek & mix
            val s = _state.value
            val useAi = aiAvailable && mic != null && (s.noiseAi || watchVoice)
            if (useAi && remover == null) remover = NoiseRemover(workRate, workChannels)
            else if (!useAi && remover != null) {
                remover?.close()
                remover = null
            }
            val voice = remover?.process(micBuf, samples, clean = s.noiseAi) ?: 0f
            if (watchVoice) {
                val loud = PcmUtils.peak(micBuf) * s.gainOf(AudioChannel.Mic)
                val talks = if (remover != null) voice > 0.6f && loud > 0.01f else loud > 0.06f
                if (talks) talkHold = 10 else if (talkHold > 0) talkHold--
                speaking = talkHold > 0
            } else speaking = false
            for (idx in bufs.indices) {
                val cs = s.channels.getValue(kinds[idx])
                quiet[idx] = if (heard[idx]) 0 else (quiet[idx] + 1).coerceAtMost(QUIET_MAX)
                // Suara yang ditunda dan sisa efeknya dihabiskan dulu.
                heard[idx] = quiet[idx] <= cs.delayMs / 20 + QUIET_TAIL
                if (!heard[idx]) continue
                delays[idx].process(bufs[idx], samples, cs.delayMs * workRate / 1000 * workChannels)
                eqs[idx].process(bufs[idx], samples, cs.eqLow, cs.eqMid, cs.eqHigh)
            }
            reverb.process(micBuf, samples, workChannels, s.micReverb)
            for (idx in bufs.indices) gains[idx] = s.gainOf(kinds[idx])
            val gMic = gains[AudioChannel.Mic.ordinal]

            // Ducking: musik turun ke ~25% saat mic bersuara, naik pelan setelah 0,6 detik diam.
            val micPeak = PcmUtils.peak(micBuf) * gMic
            val talking = s.ducking && micPeak > 0.06f
            if (talking) duckHold = 30 else if (duckHold > 0) duckHold--
            val duckTarget = if (s.ducking && duckHold > 0) 0.25f else 1f
            duckGain += (duckTarget - duckGain) * (if (duckTarget < duckGain) 0.5f else 0.08f)
            gains[AudioChannel.Music.ordinal] *= duckGain
            if ((duckHold > 0) != s.ducked) _state.update { it.copy(ducked = duckHold > 0 && s.ducking) }

            // Kompresor mic (RMS per 20 ms; attack cepat, release pelan; makeup otomatis).
            var micComp = 1f
            if (s.compressor) {
                var sum = 0.0
                for (i in 0 until samples) { val v = micBuf[i] * gMic; sum += v * v }
                val rms = sqrt(sum / samples).toFloat()
                val levelDb = if (rms > 1f) 20f * log10(rms / 32768f) else -96f
                val over = levelDb - s.compThresholdDb
                val targetDb = if (over > 0f) -over * (1f - 1f / s.compRatio) else 0f
                compGainDb += (targetDb - compGainDb) * (if (targetDb < compGainDb) 0.6f else 0.08f)
                val makeup = (-s.compThresholdDb) * (1f - 1f / s.compRatio) * 0.5f
                micComp = Math.pow(10.0, ((compGainDb + makeup) / 20f).toDouble()).toFloat()
                if (abs(compGainDb - lastReduction) > 0.5f) {
                    lastReduction = compGainDb
                    _state.update { it.copy(compReductionDb = compGainDb) }
                }
            }

            // Campur semua kanal yang berbunyi, dengan pan kiri/kanan.
            val stereo = workChannels == 2
            mixed.fill(0f)
            for (idx in bufs.indices) {
                val g = gains[idx]
                if (!heard[idx] || g == 0f) continue
                val buf = bufs[idx]
                peaks[idx] = max(peaks[idx], PcmUtils.peak(buf) * g)
                val pan = s.channels.getValue(kinds[idx]).pan
                val loud = if (idx == AudioChannel.Mic.ordinal) g * micComp else g
                val left = loud * minOf(1f, 1f - pan)
                val right = loud * minOf(1f, 1f + pan)
                if (stereo) {
                    var i = 0
                    while (i < samples) {
                        mixed[i] += buf[i] * left
                        mixed[i + 1] += buf[i + 1] * right
                        i += 2
                    }
                } else for (i in 0 until samples) mixed[i] += buf[i] * left
            }
            var framePeak = 0f
            for (v in mixed) {
                val a = abs(v)
                if (a > framePeak) framePeak = a
            }
            // Limiter: batasi puncak di -1 dBFS (attack instan, release ~200 ms).
            if (s.limiter) {
                val ceiling = 29_000f
                val needed = if (framePeak * limiterGain > ceiling) ceiling / framePeak else 1f
                limiterGain = if (needed < limiterGain) needed else (limiterGain + (1f - limiterGain) * 0.1f).coerceAtMost(1f)
            } else {
                limiterGain = 1f
            }
            for (i in 0 until samples) out[i] = PcmUtils.clamp((mixed[i] * limiterGain).toInt())
            // Tamu telepon mendengar semuanya kecuali dirinya sendiri; kalau tidak, suaranya kembali sebagai gema.
            for (input in mediaInputs) {
                val send = input.onReturn ?: continue
                val call = s.channels.getValue(AudioChannel.Call)
                val gCall = gains[AudioChannel.Call.ordinal]
                val callLeft = gCall * minOf(1f, 1f - call.pan)
                val callRight = gCall * minOf(1f, 1f + call.pan)
                for (i in 0 until samples) {
                    val own = if (i < input.partSize) input.part[i] * (if (stereo && i and 1 == 1) callRight else callLeft) else 0f
                    mediaBuf[i] = PcmUtils.clamp(((mixed[i] - own) * limiterGain).toInt())
                }
                send(mediaBuf, samples, workRate, workChannels)
            }
            // Subtitle tetap mendengar walau stream di-mute.
            for (l in pcmListeners) l.onPcm(out, samples, workRate, workChannels)
            if (s.masterMuted) out.fill(0)
            noteMaster(out, samples, stereo)

            // Monitor headset (non-blocking supaya tidak mengganggu tempo mixer).
            if (s.monitor) {
                if (monitorTrack == null) monitorTrack = createMonitorTrack()
                monitorTrack?.write(out, 0, samples, AudioTrack.WRITE_NON_BLOCKING)
            } else if (monitorTrack != null) {
                runCatching { monitorTrack?.stop() }
                monitorTrack?.release()
                monitorTrack = null
            }

            // 3. Kirim ke encoder & pendengar
            val bytes = PcmUtils.toBytes(out)
            val ts = TimeUtils.getCurrentTimeMicro()
            encoderCallback?.inputPCMData(Frame(bytes, 0, samples * 2, ts))
            for (o in extraOutputs) o.inputPCMData(Frame(bytes.copyOf(), 0, samples * 2, ts))

            // 4. Meter tiap kanal ~10x per detik
            if (++levelCounter >= 5) {
                levelCounter = 0
                levels = peaks.copyOf()
                peaks.fill(0f)
            }
        }

        remover?.close()
        speaking = false
        monitorTrack?.let { runCatching { it.stop() }; it.release() }
        closeMic()
        levels = FloatArray(peaks.size)
    }

    // ---------------------------------------------------------------- Meter

    /** Sengaja di luar [state]: level berubah terus, dan setiap perubahan state menyusun ulang layar. */
    @Volatile private var levels = FloatArray(AudioChannel.entries.size)

    /** Puncak suara kanal ini (0..1) dalam sepersepuluh detik terakhir, setelah volumenya. */
    fun level(channel: AudioChannel): Float = levels[channel.ordinal].coerceIn(0f, 1f)

    /** Puncak suara keluar sejak terakhir dibaca. Ditulis thread mixer, dibaca layar. */
    @Volatile private var masterL = 0f
    @Volatile private var masterR = 0f

    private fun noteMaster(out: ShortArray, samples: Int, stereo: Boolean) {
        var l = 0
        var r = 0
        var i = 0
        while (i < samples) {
            val a = abs(out[i].toInt())
            if (a > l) l = a
            if (stereo) {
                val b = abs(out[i + 1].toInt())
                if (b > r) r = b
                i += 2
            } else i++
        }
        if (!stereo) r = l
        if (l / 32768f > masterL) masterL = l / 32768f
        if (r / 32768f > masterR) masterR = r / 32768f
    }

    /** Isi [into] dengan puncak kiri dan kanan (0..1) sejak panggilan sebelumnya. */
    fun readMaster(into: FloatArray) {
        into[0] = masterL
        into[1] = masterR
        masterL = 0f
        masterR = 0f
    }

    // ---------------------------------------------------------------- Helper

    private fun MixerState.gainOf(ch: AudioChannel): Float {
        val c = channels[ch] ?: return 0f
        return if (c.muted) 0f else c.gain
    }

    private fun updateChannel(channel: AudioChannel, transform: (ChannelState) -> ChannelState) {
        _state.update { s -> s.copy(channels = s.channels + (channel to transform(s.channels.getValue(channel)))) }
    }

    private fun markActive(channel: AudioChannel, active: Boolean) {
        if (_state.value.channels[channel]?.active == active) return
        updateChannel(channel) { it.copy(active = active) }
    }

    private companion object {
        /** Potongan 20 ms sunyi sebelum satu kanal dilewati. */
        const val QUIET_TAIL = 10
        const val QUIET_MAX = 1_000

        /** Potongan 20 ms tanpa mic sebelum mic dibuka lagi (3 detik). */
        const val MIC_RETRY = 150

        const val WATCH_MS = 1_500L

        /** Pemeriksaan ke berapa semua masukan dilepas sebentar, dan setelah berapa kali penjelasannya ditampilkan. */
        const val REST_AT = 2
        const val MISSING_AFTER = 4
        const val REST_MS = 1_200L
    }

    private fun kindOf(d: AudioDeviceInfo, gear: List<UsbGear>): InputKind = when (d.type) {
        AudioDeviceInfo.TYPE_BUILTIN_MIC -> InputKind.Phone
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> InputKind.Headset
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> InputKind.Bluetooth
        else -> usbSoundKind(d.productName?.toString().orEmpty().removePrefix("USB-Audio - "), gear)
    }
}
