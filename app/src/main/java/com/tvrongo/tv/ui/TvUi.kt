package com.tvrongo.tv.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** Utilitare pentru interfața construită din cod (fără fișiere de layout). */
object TvUi {

    fun Int.dp(context: Context): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            this.toFloat(),
            context.resources.displayMetrics,
        ).toInt()

    /** Varianta fără receiver, pentru cod care nu are context la îndemână. */
    fun px(context: Context, value: Int): Int = with(this) { value.dp(context) }

    fun label(
        context: Context,
        text: String,
        sizeSp: Float,
        color: Int,
        bold: Boolean = false,
        maxLines: Int = 1,
    ): TextView = TextView(context).apply {
        this.text = text
        textSize = sizeSp
        setTextColor(color)
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        this.maxLines = maxLines
        ellipsize = android.text.TextUtils.TruncateAt.END
        includeFontPadding = false
    }

    /** Fundal rotunjit, cu contur opțional. */
    fun rounded(color: Int, radiusDp: Int, strokeColor: Int = Color.TRANSPARENT, strokeDp: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp.toFloat()
            setColor(color)
            if (strokeColor != Color.TRANSPARENT && strokeDp > 0) {
                setStroke(strokeDp, strokeColor)
            }
        }

    /**
     * Un buton „chip” focusabil: text + iconiță opțională, centrat,
     * cu fundal care se schimbă la focus (esențial pentru D-pad).
     */
    fun chip(
        context: Context,
        text: String,
        normalColor: Int,
        focusedColor: Int,
        focusedTextColor: Int,
        iconRes: Int? = null,
    ): TextView {
        val view = TextView(context).apply {
            this.text = text
            textSize = 14f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            includeFontPadding = false
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            setPadding(18.dp(context), 10.dp(context), 18.dp(context), 10.dp(context))
            compoundDrawablePadding = 8.dp(context)
            iconRes?.let { res ->
                val drawable = context.getDrawable(res)
                drawable?.setBounds(0, 0, 18.dp(context), 18.dp(context))
                setCompoundDrawables(drawable, null, null, null)
            }
        }
        val normal = rounded(normalColor, 20, Color.parseColor("#33FFFFFF"), 1)
        val focused = rounded(focusedColor, 20)
        view.background = normal
        view.setOnFocusChangeListener { _, hasFocus ->
            view.background = if (hasFocus) focused else normal
            view.setTextColor(if (hasFocus) focusedTextColor else Color.WHITE)
            view.scaleX = if (hasFocus) 1.06f else 1f
            view.scaleY = if (hasFocus) 1.06f else 1f
        }
        return view
    }

    /** Badge mic rotunjit (LIVE, ACUM). */
    fun badge(context: Context, text: String, background: Int, textColor: Int): TextView =
        TextView(context).apply {
            this.text = text
            textSize = 11f
            setTextColor(textColor)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(8.dp(context), 3.dp(context), 8.dp(context), 3.dp(context))
            this.background = rounded(background, 6)
        }

    /** Spațiere standard de overscan pentru televizoare. */
    fun horizontalMargin(context: Context, child: View): FrameLayout =
        FrameLayout(context).apply {
            addView(
                child,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ).apply {
                    leftMargin = 48.dp(context)
                    rightMargin = 48.dp(context)
                    topMargin = 27.dp(context)
                    bottomMargin = 27.dp(context)
                },
            )
        }

    fun vertical(context: Context, vararg children: View): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            children.forEach { addView(it) }
        }

    fun horizontal(context: Context, vararg children: View): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            children.forEach { addView(it) }
        }
}
