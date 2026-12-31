package com.yuklive.app.stream

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.View

/**
 * Tempat gambar Program di layar.
 * - SurfaceView untuk panggung utama: paling ringan.
 * - TextureView untuk Multiview. Lapisan SurfaceView terpisah dari jendela aplikasi, dan di sebagian HP tidak ikut
 *   membesar saat susunannya berganti, jadi bagian bawahnya tertinggal hitam.
 */
class ProgramView(val view: View) {
    interface Listener {
        fun onCreated()
        fun onChanged(width: Int, height: Int)
        fun onDestroyed()
    }

    var listener: Listener? = null
    var surface: Surface? = null
        private set
    var width = 0
        private set
    var height = 0
        private set
    val isValid: Boolean get() = surface?.isValid == true

    init {
        when (view) {
            is SurfaceView -> view.holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) = created(holder.surface, holder.surfaceFrame.width(), holder.surfaceFrame.height())
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = changed(width, height)
                override fun surfaceDestroyed(holder: SurfaceHolder) = destroyed()
            })
            is TextureView -> view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                    created(Surface(texture), width, height)
                    changed(width, height)
                }
                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = changed(width, height)
                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                    val old = surface
                    destroyed()
                    old?.release()
                    return true
                }
                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
            }
        }
    }

    private fun created(s: Surface, w: Int, h: Int) {
        surface = s
        width = w
        height = h
        listener?.onCreated()
    }

    private fun changed(w: Int, h: Int) {
        width = w
        height = h
        listener?.onChanged(w, h)
    }

    private fun destroyed() {
        listener?.onDestroyed()
        surface = null
    }
}
