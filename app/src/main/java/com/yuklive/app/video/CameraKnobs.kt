package com.yuklive.app.video

/** Tombol kamera yang sama di Studio dan di mode "Jadikan HP ini kamera". */
interface CameraKnobs {
    fun setExposure(e: Int)
    fun setFocusLocked(on: Boolean)
    fun setWhiteBalance(wb: WhiteBalance)
    fun setManual(f: (ManualCamera) -> ManualCamera)
}
