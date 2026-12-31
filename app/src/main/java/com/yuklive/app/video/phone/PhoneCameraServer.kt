package com.yuklive.app.video.phone

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.graphics.ImageFormat
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.media.ImageReader
import android.os.Looper
import com.yuklive.app.video.CameraController
import com.yuklive.app.video.CameraKnobs
import com.yuklive.app.video.CameraLens
import com.yuklive.app.video.CameraUiState
import com.yuklive.app.video.LensKind
import com.yuklive.app.video.ManualCamera
import com.yuklive.app.video.WhiteBalance
import com.yuklive.app.video.ndi.Ndi
import com.yuklive.app.video.pickFpsRange
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Range
import android.util.Size
import android.view.Surface
import com.yuklive.app.core.device.NetworkUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Studio yang meminta gambar dan belum pernah diizinkan. */
data class StudioRequest(val id: String, val name: String)

data class PhoneCameraState(
    val name: String = "",
    val ip: String? = null,
    val port: Int = PhoneProtocol.PORT,
    val studios: List<String> = emptyList(),
    val tally: Tally = Tally.Off,
    val request: StudioRequest? = null,
    val canFlip: Boolean = false,
    val fullHd: Boolean = true,
    val fps: Int = 30,
    /** Yang sanggup dipakai lensa ini. */
    val fpsOptions: List<Int> = listOf(30),
    /** Batas kualitas gambar yang dikirim (Mbps). */
    val mbps: Int = 8,
    val exposureLocked: Boolean = false,
    val grid: Boolean = false,
    val rtmp: OutputLink = OutputLink(),
    val ndi: OutputLink = OutputLink(),
    val micMuted: Boolean = false,
    /** Ukuran gambar yang benar-benar dipakai. */
    val width: Int = 0,
    val height: Int = 0,
    val cameraError: Boolean = false,
    /** Jaringan tidak sanggup: sebagian gambar dibuang. */
    val slow: Boolean = false,
) {
    /** Ukuran dan fps tidak boleh berubah di tengah siaran RTMP. */
    val formatLocked: Boolean get() = rtmp.active
}

/**
 * HP ini sebagai kamera: kamera → encoder H.264 → semua studio yang tersambung, dan server RTMP kalau dinyalakan.
 * NDI mengambil gambar utuh langsung dari kamera.
 * Hanya hidup selama layar Mode Kamera terbuka. Semua fungsi publik dipanggil dari main thread.
 */
@Singleton
class PhoneCameraServer @Inject constructor(@ApplicationContext private val context: Context, controller: CameraController) : CameraKnobs {
    private val prefs = context.getSharedPreferences("phone_camera", Context.MODE_PRIVATE)
    private val cameraId: String = prefs.getString("camera_id", null) ?: UUID.randomUUID().toString().also {
        prefs.edit().putString("camera_id", it).apply()
    }
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val cameras = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager

    private val _state = MutableStateFlow(
        PhoneCameraState(
            name = prefs.getString("camera_name", null) ?: Build.MODEL ?: "Kamera",
            fullHd = prefs.getBoolean("full_hd", true), fps = prefs.getInt("fps", 30), mbps = prefs.getInt("mbps", 8),
            grid = prefs.getBoolean("grid", false),
        ),
    )
    val state: StateFlow<PhoneCameraState> = _state.asStateFlow()

    private val main = Handler(Looper.getMainLooper())

    /** Lensa, zoom, dan semua pengaturan gambar. */
    private val _camera = MutableStateFlow(controller.state.value.let { CameraUiState(lenses = it.lenses, selected = it.selected) })
    val camera: StateFlow<CameraUiState> = _camera.asStateFlow()

    // ================================================================ Jaringan

    private var server: ServerSocket? = null
    private val clients = CopyOnWriteArrayList<Client>()
    private var registration: NsdManager.RegistrationListener? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private class Client(val socket: Socket) {
        val queue = FrameQueue()
        @Volatile var name = ""
        @Volatile var tally = Tally.Off
        @Volatile var accepted = false
    }

    /** Mulai menerima sambungan studio. */
    fun startServer() {
        if (server != null) return
        val s = runCatching { ServerSocket(PhoneProtocol.PORT) }.getOrElse { runCatching { ServerSocket(0) }.getOrNull() } ?: return
        server = s
        refreshAddress()
        _state.update { it.copy(port = s.localPort) }
        Thread({
            while (!s.isClosed) {
                val c = runCatching { s.accept() }.getOrNull() ?: break
                Thread({ serve(Client(c)) }, "PhoneCamClient").start()
            }
        }, "PhoneCamServer").start()
        register(s.localPort)
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        wifiLock = wifi.createWifiLock(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF,
            "OPhoneLive:camera",
        ).apply { setReferenceCounted(false) }.also { runCatching { it.acquire() } }
    }

    fun stopServer() {
        stopRtmp()
        stopNdi()
        val s = server ?: return
        server = null
        unregister()
        val open = clients.toList()
        clients.clear()
        pending?.complete(false)
        Thread {
            runCatching { s.close() }
            open.forEach { c ->
                c.queue.close()
                runCatching { c.socket.close() }
            }
        }.start()
        runCatching { wifiLock?.release() }
        wifiLock = null
        _state.update { it.copy(studios = emptyList(), tally = Tally.Off, request = null, slow = false) }
    }

    /** Alamat berubah saat pindah Wi-Fi. */
    fun refreshAddress() = _state.update { it.copy(ip = NetworkUtils.localIpv4()) }

    fun setName(name: String) {
        val n = name.trim().take(24).ifEmpty { return }
        prefs.edit().putString("camera_name", n).apply()
        _state.update { it.copy(name = n) }
        server?.let {
            unregister()
            register(it.localPort)
        }
    }

    private fun register(port: Int) {
        val info = NsdServiceInfo().apply {
            serviceName = "OPhoneCam-${cameraId.take(8)}"
            serviceType = PhoneProtocol.SERVICE
            setPort(port)
            setAttribute("id", cameraId)
            setAttribute("name", _state.value.name)
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) = Unit
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) = Unit
        }
        registration = l
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }
    }

    private fun unregister() {
        registration?.let { runCatching { nsd.unregisterService(it) } }
        registration = null
    }

    // ---- izin studio

    private var pending: CompletableFuture<Boolean>? = null
    private val approvalLock = Any()

    fun answer(allow: Boolean) {
        val r = _state.value.request ?: return
        if (allow) prefs.edit().putStringSet("trusted", trusted() + r.id).apply()
        _state.update { it.copy(request = null) }
        pending?.complete(allow)
    }

    private fun trusted(): Set<String> = prefs.getStringSet("trusted", emptySet()).orEmpty()

    /** Studio baru harus diizinkan sekali di layar HP ini. */
    private fun approve(id: String, name: String): Boolean {
        if (id in trusted()) return true
        return synchronized(approvalLock) {
            if (id in trusted()) return true
            if (server == null) return false
            val f = CompletableFuture<Boolean>()
            pending = f
            _state.update { it.copy(request = StudioRequest(id, name)) }
            val ok = runCatching { f.get(APPROVAL_SEC, TimeUnit.SECONDS) }.getOrDefault(false)
            _state.update { it.copy(request = null) }
            pending = null
            ok
        }
    }

    private fun serve(c: Client) {
        val s = c.socket
        runCatching {
            s.tcpNoDelay = true
            s.soTimeout = 5_000
            val input = DataInputStream(BufferedInputStream(s.getInputStream()))
            val out = DataOutputStream(BufferedOutputStream(s.getOutputStream(), 128 * 1024))
            if (input.readInt() != PhoneProtocol.MAGIC) return@runCatching drop(c)
            val hello = PhoneProtocol.read(input)
            if (hello.type != PhoneProtocol.HELLO) return@runCatching drop(c)
            val o = JSONObject(String(hello.data))
            c.name = o.optString("name").take(40).ifEmpty { "Studio" }
            val id = o.optString("id").take(64)
            if (id.isEmpty()) return@runCatching drop(c)

            Thread({ send(c, out) }, "PhoneCamSend").start()
            // Dibaca terpisah: tanda hidup dari studio tetap datang selama menunggu izin.
            Thread({
                runCatching {
                    while (true) {
                        val m = PhoneProtocol.read(input)
                        if (m.type == PhoneProtocol.TALLY && m.data.isNotEmpty()) {
                            c.tally = Tally.entries.getOrElse(m.data[0].toInt()) { Tally.Off }
                            refreshClients()
                        } else if (m.type == PhoneProtocol.NEED_KEY) requestKey()
                    }
                }
                drop(c)
            }, "PhoneCamRead").start()

            c.queue.offer(PhoneMessage(PhoneProtocol.WAITING, 0, 0, PhoneProtocol.EMPTY))
            if (!approve(id, c.name)) {
                c.queue.offer(PhoneMessage(PhoneProtocol.DENIED, 0, 0, PhoneProtocol.EMPTY))
                Thread.sleep(500)
                return@runCatching drop(c)
            }
            if (server == null || s.isClosed) return@runCatching drop(c)
            synchronized(streamLock) {
                config?.let { c.queue.offer(it) }
                codecData?.let { c.queue.offer(it) }
                c.accepted = true
                clients.add(c)
            }
            refreshClients()
            suspendEncoder()
            requestKey()
        }.onFailure { drop(c) }
    }

    private fun send(c: Client, out: DataOutputStream) {
        runCatching {
            while (!c.socket.isClosed) {
                val m = c.queue.take(1_000) ?: PhoneMessage(PhoneProtocol.PING, 0, 0, PhoneProtocol.EMPTY)
                PhoneProtocol.write(out, m)
                out.flush()
            }
        }
        drop(c)
    }

    private fun drop(c: Client) {
        c.queue.close()
        runCatching { c.socket.close() }
        if (clients.remove(c)) {
            refreshClients()
            suspendEncoder()
        }
    }

    private fun refreshClients() {
        val list = clients.toList()
        _state.update { st -> st.copy(studios = list.map { it.name }, tally = maxOf(list.maxOfOrNull { it.tally } ?: Tally.Off, ndiTally)) }
    }

    // ================================================================ Kamera & encoder

    private val streamLock = Any()
    private var config: PhoneMessage? = null
    private var codecData: PhoneMessage? = null

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var request: CaptureRequest.Builder? = null
    private var encoder: MediaCodec? = null
    private var encoderSurface: Surface? = null
    private var preview: Surface? = null
    private var activeArea: Rect? = null
    private var opening = 0

    /** Permukaan pratinjau siap (null = hilang). Kamera menyala selama permukaannya ada. */
    fun setPreview(surface: Surface?) {
        preview = surface
        if (surface == null) closeCamera() else openCamera()
    }

    fun flip() {
        val cam = _camera.value
        val front = cam.selected?.kind == LensKind.Front
        cam.lenses.firstOrNull { (it.kind == LensKind.Front) != front }?.let(::selectLens)
    }

    fun selectLens(lens: CameraLens) {
        if (lens == _camera.value.selected) return
        spot = null
        // Tiap lensa punya batas ISO, fokus, dan zoom sendiri.
        _camera.update { it.copy(selected = lens, zoom = 1f, torch = false, exposure = 0, focusLocked = false, manual = ManualCamera()) }
        _state.update { it.copy(exposureLocked = false) }
        if (preview != null) openCamera()
    }

    fun setFullHd(on: Boolean) {
        if (_state.value.formatLocked || on == _state.value.fullHd) return
        prefs.edit().putBoolean("full_hd", on).apply()
        _state.update { it.copy(fullHd = on) }
        if (preview != null) openCamera()
    }

    fun setFps(fps: Int) {
        if (_state.value.formatLocked || fps == _state.value.fps) return
        prefs.edit().putInt("fps", fps).apply()
        _state.update { it.copy(fps = fps) }
        if (preview != null) openCamera()
    }

    fun setMbps(mbps: Int) {
        prefs.edit().putInt("mbps", mbps).apply()
        _state.update { it.copy(mbps = mbps) }
        maxBitrate = mbps * 1_000_000
        bitrate = maxBitrate
        parameters { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bitrate) }
    }

    fun setGrid(on: Boolean) {
        prefs.edit().putBoolean("grid", on).apply()
        _state.update { it.copy(grid = on) }
    }

    fun setZoom(z: Float) = change { it.copy(zoom = z.coerceIn(it.zoomRange.start, it.zoomRange.endInclusive)) }

    fun setTorch(on: Boolean) = change { it.copy(torch = on && it.torchAvailable) }

    fun setStabilization(on: Boolean) = change { it.copy(stabilization = on) }

    override fun setExposure(e: Int) = change { it.copy(exposure = e.coerceIn(it.exposureRange.first, it.exposureRange.last)) }

    override fun setWhiteBalance(wb: WhiteBalance) = change { it.copy(whiteBalance = wb) }

    override fun setManual(f: (ManualCamera) -> ManualCamera) = change { it.copy(manual = f(it.manual)) }

    override fun setFocusLocked(on: Boolean) {
        if (!on) spot = null
        change { it.copy(focusLocked = on) }
    }

    fun setExposureLocked(on: Boolean) {
        _state.update { it.copy(exposureLocked = on) }
        applyControls()
    }

    /** Semua kembali diatur HP sendiri. */
    fun resetCamera() {
        spot = null
        _state.update { it.copy(exposureLocked = false) }
        change { it.copy(exposure = 0, focusLocked = false, whiteBalance = WhiteBalance.Auto, manual = ManualCamera()) }
    }

    /** Fokus dan terang diukur di titik yang diketuk (0..1), lalu fokusnya diam di situ sampai dikembalikan ke otomatis. */
    fun focusAt(x: Float, y: Float) {
        val area = activeArea ?: return
        val cam = _camera.value
        spot = meteringSpot(x, y, area, cam.zoom, mirrored = cam.selected?.kind == LensKind.Front, upsideDown = rotation == 180)
        change { it.copy(focusLocked = true, manual = it.manual.copy(focus = null)) }
        val b = request ?: return
        val s = session ?: return
        runCatching {
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
            s.capture(b.build(), null, handler)
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_IDLE)
            s.setRepeatingRequest(b.build(), null, handler)
        }
    }

    private var spot: MeteringRectangle? = null
    private var rotation = 0
    private var fpsRange = Range(30, 30)
    private var ndiReader: ImageReader? = null
    private var ndiThread: HandlerThread? = null
    /** Encoder ikut menerima gambar di sesi kamera sekarang. */
    private var encoding = false

    private inline fun change(f: (CameraUiState) -> CameraUiState) {
        _camera.update(f)
        applyControls()
    }

    private fun wantsEncoder() = !_state.value.ndi.active || rtmp != null || clients.isNotEmpty()

    @SuppressLint("MissingPermission")
    private fun openCamera() {
        closeCamera()
        val token = opening
        _state.update { it.copy(cameraError = false) }
        runCatching {
            val lens = _camera.value.selected ?: error("tidak ada kamera")
            val front = lens.kind == LensKind.Front
            val ch = cameras.getCameraCharacteristics(lens.cameraId)
            // Batas pengaturannya milik lensa itu sendiri, bukan milik kamera gabungannya.
            val own = lens.physicalId?.let { runCatching { cameras.getCameraCharacteristics(it) }.getOrNull() } ?: ch
            val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!
            val sizes = map.getOutputSizes(MediaCodec::class.java).orEmpty()
            val wanted = if (_state.value.fullHd) listOf(Size(1920, 1080), Size(1280, 720)) else listOf(Size(1280, 720), Size(1920, 1080))
            val size = wanted.firstOrNull { it in sizes }
                ?: sizes.filter { it.width <= 1920 && it.width % 16 == 0 }.maxByOrNull { it.width * it.height } ?: Size(1280, 720)
            activeArea = ch.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            val ranges = ch.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty().map { it.lower to it.upper }
            val shortest = map.getOutputMinFrameDuration(MediaCodec::class.java, size)
            val most = if (shortest > 0) ((1_000_000_000L + shortest / 2) / shortest).toInt() else 30
            val options = FPS_OPTIONS.filter { f -> f <= most && ranges.any { it.second == f } }.ifEmpty { listOf(30) }
            val fps = _state.value.fps.takeIf { it in options } ?: options.filter { it <= _state.value.fps }.maxOrNull() ?: options.first()
            fpsRange = pickFpsRange(ranges, fps)?.let { (low, high) -> Range(low, high) } ?: Range(fps, fps)
            val zoom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ch.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) else null
            val ev = ch.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
            val iso = own.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            val exposure = own.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            val frameNs = 1_000_000_000L / fps
            _camera.update {
                it.copy(
                    isOpen = false,
                    torchAvailable = ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true,
                    zoomRange = when {
                        lens.physicalId != null -> 1f..1f
                        zoom != null -> zoom.lower..zoom.upper.coerceAtMost(10f)
                        else -> 1f..(ch.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f).coerceIn(1f, 10f)
                    },
                    exposureRange = if (ev != null) ev.lower..ev.upper else 0..0,
                    manualSupported = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
                        ?.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR) == true,
                    isoRange = if (iso != null) iso.lower..iso.upper else 100..1600,
                    shutterRange = if (exposure != null) exposure.lower..minOf(exposure.upper, frameNs) else 125_000L..frameNs,
                    minFocusDiopter = own.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f,
                )
            }
            _state.update {
                it.copy(
                    canFlip = _camera.value.lenses.let { l -> l.any { x -> x.kind == LensKind.Front } && l.any { x -> x.kind != LensKind.Front } },
                    width = size.width, height = size.height, fps = fps, fpsOptions = options,
                )
            }
            // Layar dikunci mendatar (rotasi 90). Sensor yang dipasang terbalik diputar oleh studio.
            val sensor = ch.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            rotation = if (front) (sensor + 90) % 360 else (sensor - 90 + 360) % 360

            val t = HandlerThread("PhoneCamera").also { it.start() }
            val h = Handler(t.looper)
            thread = t
            handler = h
            startEncoder(size, rotation, fps, h)
            if (ndi != null) startNdiReader(size, fps)
            encoding = wantsEncoder()
            cameras.openCamera(lens.cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (token != opening) return camera.close()
                    device = camera
                    runCatching { startSession(camera, lens, token) }.onFailure { refused(token) }
                }
                override fun onDisconnected(camera: CameraDevice) = failed(camera)
                override fun onError(camera: CameraDevice, error: Int) = failed(camera)
                private fun failed(camera: CameraDevice) {
                    camera.close()
                    if (token == opening) _state.update { it.copy(cameraError = true) }
                }
            }, h)
        }.onFailure { _state.update { it.copy(cameraError = true) } }
    }

    @Suppress("DEPRECATION")
    private fun startSession(camera: CameraDevice, lens: CameraLens, token: Int) {
        val targets = listOfNotNull(preview?.takeIf { it.isValid }, encoderSurface.takeIf { encoding }, ndiReader?.surface)
        val b = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply { targets.forEach(::addTarget) }
        request = b
        val callback = object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) {
                if (token != opening) return
                session = s
                _camera.update { it.copy(isOpen = true) }
                applyControls()
            }
            override fun onConfigureFailed(s: CameraCaptureSession) = refused(token)
        }
        if (lens.physicalId != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val outputs = targets.map { OutputConfiguration(it).apply { setPhysicalCameraId(lens.physicalId) } }
            camera.createCaptureSessionByOutputConfigurations(outputs, callback, handler)
        } else camera.createCaptureSession(targets, callback, handler)
    }

    /** Kameranya menolak susunan ini: lepas dulu yang paling berat, baru menyerah. */
    private fun refused(token: Int) {
        main.post {
            if (token != opening) return@post
            val lens = _camera.value.selected
            val back = _camera.value.lenses.firstOrNull { it.physicalId == null && it.kind == LensKind.Back }
            when {
                ndi != null -> {
                    stopNdi()
                    _state.update { it.copy(ndi = OutputLink(OutputStatus.Failed, detail = NDI_CAMERA_REFUSED)) }
                }
                lens?.physicalId != null && back != null -> {
                    // Lensa ini tidak dibuka pabriknya untuk aplikasi lain.
                    _camera.update { c -> c.copy(lenses = c.lenses - lens) }
                    selectLens(back)
                }
                else -> _state.update { it.copy(cameraError = true) }
            }
        }
    }

    /** Terapkan pengaturan ke sesi yang sedang berjalan. */
    private fun applyControls() {
        val b = request ?: return
        val s = session ?: return
        runCatching {
            b.tune(_camera.value, _state.value.exposureLocked, spot, fpsRange, activeArea)
            s.setRepeatingRequest(b.build(), null, handler)
        }
    }

    private fun closeCamera() {
        opening++
        runCatching { session?.close() }
        session = null
        request = null
        runCatching { device?.close() }
        device = null
        _camera.update { it.copy(isOpen = false) }
        runCatching { ndiReader?.close() }
        ndiReader = null
        ndiThread?.quitSafely()
        ndiThread = null
        val e = encoder
        encoder = null
        runCatching { e?.stop() }
        runCatching { e?.release() }
        encoderSurface?.release()
        encoderSurface = null
        thread?.quitSafely()
        thread = null
        handler = null
        synchronized(streamLock) {
            config = null
            codecData = null
            codecRaw = null
        }
    }

    private var maxBitrate = 0
    private var bitrate = 0
    private var lastDrop = 0L
    private var lastCheck = 0L
    private var codecRaw: ByteArray? = null
    /** Selisih jam kamera terhadap jam suara (µs), dihitung di gambar pertama. */
    private var clockShift: Long? = null

    private fun startEncoder(size: Size, rotation: Int, fps: Int, h: Handler) {
        maxBitrate = _state.value.mbps * 1_000_000
        clockShift = null
        bitrate = maxBitrate
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, size.width, size.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
        }
        val e = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        encoder = e
        synchronized(streamLock) {
            config = PhoneMessage(
                PhoneProtocol.CONFIG, 0, 0,
                JSONObject().put("w", size.width).put("h", size.height).put("rot", rotation).toString().toByteArray(),
            )
        }
        e.setCallback(object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) = Unit
            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) = _state.update { it.copy(cameraError = true) }
            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) = Unit
            override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                runCatching {
                    val buf = codec.getOutputBuffer(index)
                    if (buf != null && info.size > 0) {
                        val data = ByteArray(info.size)
                        buf.position(info.offset)
                        buf.get(data)
                        deliver(data, info)
                    }
                    codec.releaseOutputBuffer(index, false)
                }
            }
        }, h)
        e.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoderSurface = e.createInputSurface()
        e.start()
        suspendEncoder()
    }

    private fun deliver(data: ByteArray, info: MediaCodec.BufferInfo) {
        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
            synchronized(streamLock) {
                val m = PhoneMessage(PhoneProtocol.CODEC, 0, 0, data)
                codecData = m
                codecRaw = data
                clients.forEach { c ->
                    config?.let { c.queue.offer(it) }
                    c.queue.offer(m)
                }
            }
            rtmp?.let { configure(it, data) }
            return
        }
        val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
        val m = PhoneMessage(PhoneProtocol.FRAME, if (key) PhoneProtocol.FLAG_KEY else 0, info.presentationTimeUs, data)
        var dropped = false
        synchronized(streamLock) { clients.forEach { if (!it.queue.offer(m)) dropped = true } }
        rtmp?.let { out ->
            val shift = clockShift ?: clockOffset(info.presentationTimeUs).also { clockShift = it }
            out.video(data, key, info.presentationTimeUs + shift)
            val now = SystemClock.elapsedRealtime()
            if (now - lastCheck > 1_000) {
                lastCheck = now
                if (out.congested) dropped = true
            }
        }
        adapt(dropped)
    }

    /** Jaringan tidak sanggup → kecilkan bitrate; lancar lagi → naikkan pelan-pelan. */
    private fun adapt(dropped: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (dropped) {
            lastDrop = now
            bitrate = (bitrate * 0.65f).toInt().coerceAtLeast(MIN_BITRATE)
            _state.update { it.copy(slow = true) }
            requestKey()
        } else if (bitrate < maxBitrate && now - lastDrop > 10_000) {
            lastDrop = now - 5_000
            bitrate = (bitrate * 1.15f).toInt().coerceAtMost(maxBitrate)
            if (bitrate >= maxBitrate * 0.7f) _state.update { it.copy(slow = false) }
        } else return
        parameters { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bitrate) }
    }

    private fun requestKey() = parameters { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }

    /** Tanpa penerima encoder diistirahatkan supaya HP tidak panas. */
    private fun suspendEncoder() {
        parameters { putInt(MediaCodec.PARAMETER_KEY_SUSPEND, if (clients.isEmpty() && rtmp == null) 1 else 0) }
        // Selama hanya NDI yang menyala, encodernya tidak ikut di sesi kamera.
        main.post { if (preview != null && device != null && !encoding && wantsEncoder()) openCamera() }
    }

    // ================================================================ Output langsung

    @Volatile private var rtmp: CameraRtmp? = null
    @Volatile private var ndi: CameraNdi? = null
    @Volatile private var ndiTally = Tally.Off
    private var multicast: WifiManager.MulticastLock? = null

    private val mic = CameraMic { pcm, count, ts ->
        rtmp?.sound(pcm, count, ts)
        ndi?.sound(pcm, count)
    }

    fun setMicMuted(on: Boolean) {
        mic.muted = on
        _state.update { it.copy(micMuted = on) }
    }

    private fun updateMic() = if (rtmp != null || ndi != null) mic.start() else mic.stop()

    private fun configure(out: CameraRtmp, data: ByteArray) = _state.value.let { out.config(data, it.width, it.height, it.fps) }

    /** Siarkan kamera ini langsung ke [routes] (alamat yang sama lewat beberapa jalur). */
    fun startRtmp(name: String, routes: List<String>) {
        if (rtmp != null || routes.isEmpty()) return
        lateinit var out: CameraRtmp
        out = CameraRtmp(
            routes,
            onStatus = { status, detail ->
                main.post {
                    if (rtmp !== out) return@post
                    if (status == OutputStatus.Failed) {
                        rtmp = null
                        updateMic()
                        suspendEncoder()
                    }
                    _state.update { it.copy(rtmp = OutputLink(status, name, detail)) }
                }
            },
            needKey = ::requestKey,
        )
        _state.update { it.copy(rtmp = OutputLink(OutputStatus.Connecting, name)) }
        rtmp = out
        synchronized(streamLock) { codecRaw }?.let { configure(out, it) }
        updateMic()
        suspendEncoder()
        out.start()
    }

    fun stopRtmp() {
        val out = rtmp
        rtmp = null
        out?.stop()
        updateMic()
        suspendEncoder()
        _state.update { it.copy(rtmp = OutputLink()) }
    }

    /** Tampil di jaringan sebagai source NDI dengan nama kamera ini. */
    fun startNdi() {
        if (ndi != null) return
        val name = _state.value.name
        val out = CameraNdi()
        ndi = out
        _state.update { it.copy(ndi = OutputLink(OutputStatus.Connecting, name)) }
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        multicast = wifi.createMulticastLock("OPhoneLive:ndi-out").apply { setReferenceCounted(false) }.also { runCatching { it.acquire() } }
        Thread({
            val ok = runCatching { out.open(name) }.getOrDefault(false)
            main.post {
                if (ndi !== out) {
                    Thread { out.close() }.start()
                    return@post
                }
                if (!ok) {
                    stopNdi()
                    _state.update { it.copy(ndi = OutputLink(OutputStatus.Failed, detail = Ndi.problem.orEmpty())) }
                    return@post
                }
                _state.update { it.copy(ndi = OutputLink(OutputStatus.On, name)) }
                updateMic()
                if (preview != null) openCamera()
                watchNdi(out)
            }
        }, "PhoneNdiOpen").start()
    }

    fun stopNdi() {
        val out = ndi ?: return _state.update { it.copy(ndi = OutputLink()) }
        ndi = null
        ndiTally = Tally.Off
        updateMic()
        _state.update { it.copy(ndi = OutputLink()) }
        refreshClients()
        if (preview != null && ndiReader != null) openCamera()
        // Menutupnya menunggu gambar terakhir selesai dikirim.
        Thread { out.close() }.start()
        runCatching { multicast?.release() }
        multicast = null
    }

    private var ndiViewers = 0

    private fun watchNdi(out: CameraNdi) {
        if (ndi !== out) return
        val n = out.viewers()
        val t = out.tally()
        ndiViewers = n
        if (n != _state.value.ndi.viewers) _state.update { it.copy(ndi = it.ndi.copy(viewers = n)) }
        if (t != ndiTally) {
            ndiTally = t
            refreshClients()
        }
        main.postDelayed({ watchNdi(out) }, 300)
    }

    private fun startNdiReader(size: Size, fps: Int) {
        val t = HandlerThread("PhoneNdi").also { it.start() }
        ndiThread = t
        val turned = rotation == 180
        ndiReader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 3).apply {
            setOnImageAvailableListener({ r ->
                runCatching {
                    r.acquireLatestImage()?.use { img ->
                        // Tanpa penerima tidak perlu dikompres.
                        if (ndiViewers > 0) ndi?.video(img, fps, turned)
                    }
                }
            }, Handler(t.looper))
        }
    }

    private fun parameters(fill: Bundle.() -> Unit) {
        runCatching { encoder?.setParameters(Bundle().apply(fill)) }
    }

    companion object {
        val FPS_OPTIONS = listOf(24, 25, 30, 60)
        val MBPS_OPTIONS = listOf(4, 6, 8, 12, 20)

        /** Kamera HP ini tidak sanggup memberi gambar untuk NDI. */
        const val NDI_CAMERA_REFUSED = "camera"
        private const val MIN_BITRATE = 1_000_000
        private const val APPROVAL_SEC = 60L
    }
}
