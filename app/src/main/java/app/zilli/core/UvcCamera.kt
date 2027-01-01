package app.zilli.core

import android.content.Context
import android.graphics.Bitmap
import android.hardware.usb.UsbManager
import android.view.SurfaceView
import com.jiangdg.ausbc.utils.CameraUtils

/** Counts UVC cameras currently plugged in, without opening anything (used to show or hide the USB switch). */
object UsbCameras {
    fun count(ctx: Context): Int = runCatching {
        val um = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
        um.deviceList.values.count { CameraUtils.isUsbCamera(it) }
    }.getOrDefault(0)
}

/**
 * External USB (UVC) webcam source: opens the first attached camera and hands its NV21 frames to [onFrame].
 * Visible light only, the app never turns on any infrared light. Frames stay in memory and are never stored.
 */
class UvcCamera(
    ctx: Context,
    onStatus: (String) -> Unit,
    onFrame: (ByteArray, Int, Int) -> Unit,
    onError: (String) -> Unit
) {
    private val bridge = UvcBridge(ctx, object : UvcBridge.Listener {
        override fun onStatus(msg: String) = onStatus(msg)
        override fun onError(msg: String) = onError(msg)
        override fun onFrame(nv21: ByteArray, width: Int, height: Int) = onFrame(nv21, width, height)
    })

    fun start(v: SurfaceView) = bridge.start(v)

    fun stop() = bridge.stop()
}

/** NV21 (YUV 4:2:0 semi-planar) to an ARGB bitmap, integer maths only so it stays fast on a weak phone. */
internal object Nv21 {
    fun toBitmap(data: ByteArray, w: Int, h: Int): Bitmap {
        val pixels = IntArray(w * h)
        val frameSize = w * h
        for (j in 0 until h) {
            val uvRow = frameSize + (j shr 1) * w
            var p = j * w
            for (i in 0 until w) {
                val y = data[p].toInt() and 0xff
                val uvIdx = uvRow + (i and 0xfffe)
                val v = (data[uvIdx + 1].toInt() and 0xff) - 128
                val u = (data[uvIdx].toInt() and 0xff) - 128
                var r = y + ((91881 * v) shr 16)
                var g = y - ((22554 * u + 46802 * v) shr 16)
                var b = y + ((116130 * u) shr 16)
                if (r < 0) r = 0 else if (r > 255) r = 255
                if (g < 0) g = 0 else if (g > 255) g = 255
                if (b < 0) b = 0 else if (b > 255) b = 255
                pixels[p] = -0x1000000 or (r shl 16) or (g shl 8) or b
                p++
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }
}
