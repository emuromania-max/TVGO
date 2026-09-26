package com.tvrongo.tv.ui

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.view.SurfaceView

/**
 * SurfaceView care își păstrează raportul de aspect al video-ului,
 * ca imaginea să nu fie întinsă pe tot ecranul televizorului.
 */
class AspectSurfaceView(context: Context) : SurfaceView(context) {

    private var videoWidth = 0
    private var videoHeight = 0

    fun setVideoSize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        videoWidth = width
        videoHeight = height
        holder.setFixedSize(width, height)
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        var width = View.getDefaultSize(videoWidth, widthMeasureSpec)
        var height = View.getDefaultSize(videoHeight, heightMeasureSpec)
        if (videoWidth > 0 && videoHeight > 0) {
            val widthSpecSize = MeasureSpec.getSize(widthMeasureSpec)
            val heightSpecSize = MeasureSpec.getSize(heightMeasureSpec)
            val ratio = videoWidth.toFloat() / videoHeight.toFloat()
            if (widthSpecSize.toFloat() / heightSpecSize.toFloat() > ratio) {
                width = (heightSpecSize * ratio).toInt()
            } else {
                height = (widthSpecSize / ratio).toInt()
            }
        }
        setMeasuredDimension(width, height)
    }
}
