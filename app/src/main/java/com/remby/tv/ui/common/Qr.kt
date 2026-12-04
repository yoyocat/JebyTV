package com.remby.tv.ui.common

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * 生成二维码位图。
 *
 * 电视背景是深色的，二维码必须**自带白底** —— 只有黑块、没有白底的话，
 * 手机相机分不清哪是模块哪是背景，扫不出来。静区（MARGIN）也要留够，
 * 留 2 个模块，电视上远一点也能扫。
 *
 * 出错返回 null，调用方把二维码那块整个藏起来（不能显示一个空白框）。
 */
fun qrBitmap(text: String, sizePx: Int): Bitmap? = try {
    val hints = mapOf(
        EncodeHintType.MARGIN to 2,
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
    )
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val w = m.width
    val h = m.height
    val px = IntArray(w * h)
    for (y in 0 until h) {
        val row = y * w
        for (x in 0 until w) {
            px[row + x] = if (m.get(x, y)) Color.BLACK else Color.WHITE
        }
    }
    Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
        setPixels(px, 0, w, 0, 0, w, h)
    }
} catch (e: Throwable) {
    null
}
