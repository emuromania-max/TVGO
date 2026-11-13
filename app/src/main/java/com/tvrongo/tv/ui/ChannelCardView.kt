package com.tvrongo.tv.ui

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.tvrongo.tv.data.Channel
import com.tvrongo.tv.util.ImageLoader
import com.tvrongo.tv.util.Icons

/**
 * Cardul unui canal, construit din cod.
 *
 * Comportament de telecomandă:
 *  - focusabil, cu scalare la focus ( feedback vizibil de la 3 metri)
 *  - logo descărcat leneș, cu inițiala numelui ca rezervă
 *  - stea de favorite și badge LIVE activate din exterior
 */
class ChannelCardView(context: Context) : FrameLayout(context) {

    private fun Int.dp(): Int = TvUi.px(context, this)

    private val logo: ImageView
    private val placeholder: TextView
    private val nameView: TextView
    private val nowView: TextView
    private val liveBadge: TextView
    private val starView: ImageView

    var channel: Channel? = null
        private set

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        isClickable = true

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(10.dp(), 12.dp(), 10.dp(), 12.dp())
            background = TvUi.rounded(
                Color.parseColor("#FF121A24"),
                14,
                Color.parseColor("#1FFFFFFF"),
                1,
            )
        }

        val logoBox = FrameLayout(context).apply {
            val size = 96.dp()
            addView(
                ImageView(context).apply {
                    logo = this
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    adjustViewBounds = true
                },
                FrameLayout.LayoutParams(size, size, Gravity.CENTER),
            )
            addView(
                TvUi.label(context, "", 22f, Color.parseColor("#FF00E5C7"), bold = true).apply {
                    placeholder = this
                    gravity = Gravity.CENTER
                    visibility = View.GONE
                },
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER,
                ),
            )
            addView(
                TvUi.badge(context, "LIVE", Color.parseColor("#FFE5484D"), Color.WHITE).apply {
                    liveBadge = this
                    visibility = View.GONE
                },
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.START,
                ),
            )
            addView(
                ImageView(context).apply {
                    starView = this
                    setImageDrawable(Icons.star(0xFF00E5C7.toInt(), TvUi.px(context, 18)))
                    setColorFilter(Color.parseColor("#FFFFB300"))
                    visibility = View.GONE
                },
                FrameLayout.LayoutParams(
                    22.dp(),
                    22.dp(),
                    Gravity.TOP or Gravity.END,
                ),
            )
        }
        card.addView(
            logoBox,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        card.addView(
            TvUi.label(context, "", 15f, Color.parseColor("#FFF3F7FA"), bold = true, maxLines = 2).apply {
                nameView = this
                gravity = Gravity.CENTER
                setPadding(2.dp(), 10.dp(), 2.dp(), 0)
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        card.addView(
            TvUi.label(context, "", 12f, Color.parseColor("#FF9AACBB"), maxLines = 1).apply {
                nowView = this
                gravity = Gravity.CENTER
                setPadding(2.dp(), 4.dp(), 2.dp(), 0)
            },
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        addView(
            card,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )

        val focusDrawable = TvUi.rounded(
            Color.parseColor("#FF1F3A45"),
            14,
            Color.parseColor("#FF00E5C7"),
            2,
        )
        val normalDrawable = TvUi.rounded(
            Color.parseColor("#FF121A24"),
            14,
            Color.parseColor("#1FFFFFFF"),
            1,
        )
        setOnFocusChangeListener { _, hasFocus ->
            card.background = if (hasFocus) focusDrawable else normalDrawable
            animate().cancel()
            val scale = if (hasFocus) 1.08f else 1f
            scaleX = scale
            scaleY = scale
            translationZ = if (hasFocus) 8f else 0f
        }
    }

    fun bind(
        channel: Channel,
        nowLabel: String?,
        isFavorite: Boolean,
        images: ImageLoader,
    ) {
        this.channel = channel
        nameView.text = channel.name
        nowView.text = nowLabel?.takeIf { it.isNotBlank() } ?: ""
        nowView.visibility = if (nowLabel.isNullOrBlank()) View.GONE else View.VISIBLE
        liveBadge.visibility = if (!nowLabel.isNullOrBlank()) View.VISIBLE else View.GONE
        starView.visibility = if (isFavorite) View.VISIBLE else View.GONE

        val url = channel.logoUrl
        if (url.isNullOrBlank()) {
            logo.setImageDrawable(null)
            placeholder.text = channel.name.take(1).uppercase()
            placeholder.visibility = View.VISIBLE
        } else {
            placeholder.visibility = View.GONE
            images.load(url, logo)
        }
        contentDescription = channel.name
    }

    companion object {
        const val CARD_WIDTH_DP = 148
        const val CARD_HEIGHT_DP = 176
    }
}
