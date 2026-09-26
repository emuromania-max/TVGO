package com.tvrongo.tv.util

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * Iconițe desenate din cod, fără resurse.
 *
 * Aplicația finală pornește de la APK-ul original și folosește tabela lui de
 * resurse. Iconițele proprii ar fi trebuit adăugate în arsc-ul originalului, așa
 * că în loc să modificăm tabela de resurse le desenăm direct pe canvas.
 * Formele sunt simple și sigure: stea, săgeată circulară, triunghi, linii.
 */
object Icons {

    /** Stea cu cinci colțuri — pentru favorite și amintiri. */
    fun star(color: Int, sizePx: Int): Drawable = shape(sizePx, color) { canvas, paint ->
        paint.style = Paint.Style.FILL
        val radius = sizePx / 2f
        val inner = radius * 0.42f
        val path = Path()
        var angle = -Math.PI / 2
        var first = true
        repeat(10) { index ->
            val r = if (index % 2 == 0) radius else inner
            val x = radius + (r * Math.cos(angle)).toFloat()
            val y = radius + (r * Math.sin(angle)).toFloat()
            if (first) {
                path.moveTo(x, y)
                first = false
            } else {
                path.lineTo(x, y)
            }
            angle += Math.PI / 5
        }
        path.close()
        canvas.drawPath(path, paint)
    }

    /** Săgeată circulară — pentru „Reîmprospătează”. */
    fun refresh(color: Int, sizePx: Int): Drawable = shape(sizePx, color) { canvas, paint ->
        val radius = sizePx * 0.34f
        val center = sizePx / 2f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = sizePx * 0.11f
        paint.strokeCap = Paint.Cap.ROUND
        canvas.drawArc(
            RectF(center - radius, center - radius, center + radius, center + radius),
            -70f, 265f, false, paint,
        )
        // Vârful săgeții, în capătul din dreapta-sus al arcului.
        val tipX = center + radius * 0.86f
        val tipY = center - radius * 0.50f
        val head = sizePx * 0.26f
        paint.style = Paint.Style.FILL
        val path = Path().apply {
            moveTo(tipX + head * 0.30f, tipY - head * 0.55f)
            lineTo(tipX - head * 0.75f, tipY + head * 0.10f)
            lineTo(tipX + head * 0.05f, tipY + head * 0.85f)
            close()
        }
        canvas.drawPath(path, paint)
    }

    /** Triunghi — pentru redare. */
    fun play(color: Int, sizePx: Int): Drawable = shape(sizePx, color) { canvas, paint ->
        paint.style = Paint.Style.FILL
        val inset = sizePx * 0.20f
        val path = Path().apply {
            moveTo(inset, inset)
            lineTo(sizePx - inset, sizePx / 2f)
            lineTo(inset, sizePx - inset)
            close()
        }
        canvas.drawPath(path, paint)
    }

    /** Trei linii — pentru grilă/ghid. */
    fun guide(color: Int, sizePx: Int): Drawable = shape(sizePx, color) { canvas, paint ->
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = sizePx * 0.12f
        paint.strokeCap = Paint.Cap.ROUND
        val left = sizePx * 0.16f
        val right = sizePx * 0.84f
        for (index in 0 until 3) {
            val y = sizePx * (0.26f + index * 0.24f)
            canvas.drawLine(left, y, right, y, paint)
        }
    }

    /** Cerc cu punct și linie — pentru diagnostică. */
    fun info(color: Int, sizePx: Int): Drawable = shape(sizePx, color) { canvas, paint ->
        val center = sizePx / 2f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = sizePx * 0.10f
        canvas.drawCircle(center, center, sizePx * 0.38f, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(center, sizePx * 0.30f, sizePx * 0.075f, paint)
        canvas.drawRect(
            center - sizePx * 0.06f,
            sizePx * 0.45f,
            center + sizePx * 0.06f,
            sizePx * 0.70f,
            paint,
        )
    }

    /** Punct plin — pentru stări. */
    fun dot(color: Int, sizePx: Int): Drawable = shape(sizePx, color) { canvas, paint ->
        paint.style = Paint.Style.FILL
        canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx * 0.40f, paint)
    }

    private fun shape(
        sizePx: Int,
        color: Int,
        draw: (Canvas, Paint) -> Unit,
    ): Drawable = object : Drawable() {

        override fun getIntrinsicWidth(): Int = sizePx

        override fun getIntrinsicHeight(): Int = sizePx

        override fun draw(canvas: Canvas) {
            draw(canvas, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        }

        override fun setAlpha(alpha: Int) = Unit

        override fun setColorFilter(filter: ColorFilter?) = Unit

        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
