package com.bumustudios.dualcam.camera

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader

object CropMath {
    /** Centre-crop of a [srcW]x[srcH] image to the aspect of [dstW]x[dstH]: left, top, right, bottom in source pixels. */
    fun centerCrop(srcW: Int, srcH: Int, dstW: Float, dstH: Float): FloatArray {
        val srcA = srcW.toFloat() / srcH
        val dstA = dstW / dstH
        return if (srcA > dstA) {
            val w = srcH * dstA; val l = (srcW - w) / 2f
            floatArrayOf(l, 0f, l + w, srcH.toFloat())
        } else {
            val h = srcW / dstA; val t = (srcH - h) / 2f
            floatArrayOf(0f, t, srcW.toFloat(), t + h)
        }
    }
}

/** CPU composition of two stills into the chosen layout: used by the sequential dual photo mode. Same slots as the GL path. */
object PhotoComposer {
    /** A still upright for the portrait phone, turned a quarter for a landscape frame ([turn] as in LayoutMath); the same bitmap for NONE. */
    fun turn(src: Bitmap, turn: FrameTurn): Bitmap = when (turn) {
        FrameTurn.NONE -> src
        // CW (phone top to the right): the scene's up is the picture's left side, so the picture turns clockwise to stand upright.
        FrameTurn.CW -> Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { postRotate(90f) }, true)
        FrameTurn.CCW -> Bitmap.createBitmap(src, 0, 0, src.width, src.height, Matrix().apply { postRotate(-90f) }, true)
    }

    fun compose(back: Bitmap, front: Bitmap, spec: LayoutSpec, outW: Int, outH: Int, mirrorFront: Boolean): Bitmap {
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.BLACK)
        for (slot in LayoutMath.slots(spec, outW, outH)) {
            val src = if (slot.cam == Cam.BACK) back else front
            val dest = RectF(slot.rect.l * outW, slot.rect.t * outH, slot.rect.r * outW, slot.rect.b * outH)
            val c = CropMath.centerCrop(src.width, src.height, dest.width(), dest.height())
            val m = Matrix().apply {
                setRectToRect(RectF(c[0], c[1], c[2], c[3]), dest, Matrix.ScaleToFit.FILL)
                if (slot.cam == Cam.FRONT && mirrorFront) postScale(-1f, 1f, dest.centerX(), dest.centerY())
            }
            val shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(m) }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
            if (slot.shadow) {
                val sh = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; setShadowLayer(dest.width() * 0.04f, 0f, dest.width() * 0.02f, 0x73000000) }
                drawShape(canvas, slot, dest, sh)
            }
            drawShape(canvas, slot, dest, paint)
            if (slot.borderPx > 0f) {
                val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = slot.borderPx; color = slot.borderColor }
                val inset = slot.borderPx / 2f
                drawShape(canvas, slot, RectF(dest.left + inset, dest.top + inset, dest.right - inset, dest.bottom - inset), stroke)
            }
        }
        return out
    }

    private fun drawShape(c: Canvas, slot: Slot, r: RectF, p: Paint) = when (slot.shape) {
        SlotShape.RECT -> c.drawRect(r, p)
        SlotShape.ROUNDED -> c.drawRoundRect(r, slot.radiusPx, slot.radiusPx, p)
        SlotShape.CIRCLE -> c.drawOval(r, p)
    }
}
