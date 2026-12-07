/*  Copyright (C) 2026 Gadgetbridge contributors

    This file is part of Gadgetbridge.

    Gadgetbridge is free software: you can redistribute it and/or modify
    it under the terms of the GNU Affero General Public License as published
    by the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Gadgetbridge is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU Affero General Public License for more details.

    You should have received a copy of the GNU Affero General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>. */
package nodomain.freeyourgadget.gadgetbridge.devices.moyoung

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.withSave
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Interactive watch-screen preview supporting tap-to-select, drag-to-reposition widgets
 * with horizontal center snapping, and direct background photo panning.
 */
class MoyoungWatchFacePreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    interface Listener {
        fun onWidgetSelected(widgetId: WidgetId)
        fun onWidgetMoved(widgetId: WidgetId, x: Int, y: Int)
        fun onPhotoPanned(panX: Float, panY: Float)
    }

    var listener: Listener? = null
    var forcePhotoPan: Boolean = false

    private var design: MoyoungWatchFaceDesign = MoyoungWatchFaceDesign()
    private var previewBitmap: Bitmap? = null
    private var selectedWidget: WidgetId? = WidgetId.TIME
    private var snappedCenterX: Boolean = false

    private val bezelRect = RectF()
    private val screenRect = RectF()
    private val highlightRect = RectF()
    private val screenClipPath = Path()

    private val bezelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.rgb(26, 28, 34)
    }
    private val bezelStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 2f
        color = Color.rgb(66, 72, 84)
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.8f
        color = Color.rgb(0, 229, 255)
        pathEffect = DashPathEffect(floatArrayOf(10f, 6f), 0f)
    }
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.2f
        color = Color.argb(190, 0, 229, 255)
    }

    private var draggingWidget: WidgetId? = null
    private var draggingPhoto: Boolean = false
    private var downTouchX = 0f
    private var downTouchY = 0f
    private var initialWidgetX = 0
    private var initialWidgetY = 0
    private var initialPanX = 0f
    private var initialPanY = 0f

    fun updateState(
        design: MoyoungWatchFaceDesign,
        mockupBitmap: Bitmap,
        selectedWidget: WidgetId?,
    ) {
        this.design = design
        this.previewBitmap = mockupBitmap
        this.selectedWidget = selectedWidget
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val aspect = design.watchWidth.toFloat() / design.watchHeight.coerceAtLeast(1).toFloat()
        val maxW = MeasureSpec.getSize(widthMeasureSpec)
        val maxH = MeasureSpec.getSize(heightMeasureSpec)
        val wMode = MeasureSpec.getMode(widthMeasureSpec)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)

        var w = if (wMode == MeasureSpec.UNSPECIFIED) (240 * resources.displayMetrics.density).roundToInt() else maxW
        var h = (w / aspect).roundToInt()

        if (hMode != MeasureSpec.UNSPECIFIED && h > maxH) {
            h = maxH
            w = (h * aspect).roundToInt()
        }
        if (wMode != MeasureSpec.UNSPECIFIED && w > maxW) {
            w = maxW
            h = (w / aspect).roundToInt()
        }
        setMeasuredDimension(w.coerceAtLeast(1), h.coerceAtLeast(1))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val pad = resources.displayMetrics.density * 8f
        val availW = (w - pad * 2f).coerceAtLeast(1f)
        val availH = (h - pad * 2f).coerceAtLeast(1f)
        val scale = min(availW / design.watchWidth, availH / design.watchHeight)
        val drawW = design.watchWidth * scale
        val drawH = design.watchHeight * scale
        val left = (w - drawW) / 2f
        val top = (h - drawH) / 2f
        screenRect.set(left, top, left + drawW, top + drawH)
        bezelRect.set(left - pad * 0.7f, top - pad * 0.7f, screenRect.right + pad * 0.7f, screenRect.bottom + pad * 0.7f)
        val screenRadius = resources.displayMetrics.density * 14f
        screenClipPath.reset()
        screenClipPath.addRoundRect(screenRect, screenRadius, screenRadius, Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bezelRadius = resources.displayMetrics.density * 18f

        canvas.drawRoundRect(bezelRect, bezelRadius, bezelRadius, bezelPaint)
        canvas.drawRoundRect(bezelRect, bezelRadius, bezelRadius, bezelStrokePaint)

        canvas.withSave {
            clipPath(screenClipPath)

            previewBitmap?.let { bmp ->
                if (!bmp.isRecycled) {
                    drawBitmap(bmp, null, screenRect, bitmapPaint)
                }
            }

            if (snappedCenterX && draggingWidget != null) {
                val centerX = screenRect.centerX()
                drawLine(centerX, screenRect.top, centerX, screenRect.bottom, guidePaint)
            }

            val activeId = selectedWidget
            if (activeId != null && !forcePhotoPan) {
                val placement = design.widgets[activeId]
                if (placement != null && placement.enabled) {
                    val size = design.widgetDimensions(activeId)
                    val sx = screenRect.width() / design.watchWidth
                    val sy = screenRect.height() / design.watchHeight
                    val pad = 3f * sx
                    highlightRect.set(
                        screenRect.left + placement.x * sx - pad,
                        screenRect.top + placement.y * sy - pad,
                        screenRect.left + (placement.x + size.width) * sx + pad,
                        screenRect.top + (placement.y + size.height) * sy + pad,
                    )
                    drawRoundRect(highlightRect, 6f, 6f, selectionPaint)
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (screenRect.width() <= 0f || screenRect.height() <= 0f) return false
        val sx = screenRect.width() / design.watchWidth
        val sy = screenRect.height() / design.watchHeight

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downTouchX = event.x
                downTouchY = event.y
                snappedCenterX = false
                draggingWidget = null
                draggingPhoto = false

                if (forcePhotoPan && design.photoBitmap != null) {
                    draggingPhoto = true
                    initialPanX = design.photoPanX
                    initialPanY = design.photoPanY
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }

                val watchX = (event.x - screenRect.left) / sx
                val watchY = (event.y - screenRect.top) / sy
                val hit = design.enabledWidgetBounds()
                    .filter { it.contains(watchX, watchY, touchPadding = 8f) }
                    .minByOrNull { it.width * it.height }

                if (hit != null) {
                    draggingWidget = hit.id
                    selectedWidget = hit.id
                    initialWidgetX = hit.x
                    initialWidgetY = hit.y
                    listener?.onWidgetSelected(hit.id)
                    parent?.requestDisallowInterceptTouchEvent(true)
                    invalidate()
                    return true
                }

                if (design.photoBitmap != null) {
                    draggingPhoto = true
                    initialPanX = design.photoPanX
                    initialPanY = design.photoPanY
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                val activeWidget = draggingWidget
                if (activeWidget != null) {
                    val dx = ((event.x - downTouchX) / sx).roundToInt()
                    val dy = ((event.y - downTouchY) / sy).roundToInt()
                    val size = design.widgetDimensions(activeWidget)
                    val maxX = (design.watchWidth - size.width).coerceAtLeast(0)
                    val maxY = (design.watchHeight - size.height).coerceAtLeast(0)

                    var nextX = (initialWidgetX + dx).coerceIn(0, maxX)
                    val nextY = (initialWidgetY + dy).coerceIn(0, maxY)
                    val centerTargetX = (design.watchWidth - size.width) / 2
                    if (abs(nextX - centerTargetX) <= 4) {
                        nextX = centerTargetX
                        snappedCenterX = true
                    } else {
                        snappedCenterX = false
                    }
                    listener?.onWidgetMoved(activeWidget, nextX, nextY)
                    return true
                }

                if (draggingPhoto) {
                    val panDx = (event.x - downTouchX) / (screenRect.width() * 0.45f)
                    val panDy = (event.y - downTouchY) / (screenRect.height() * 0.45f)
                    listener?.onPhotoPanned(
                        (initialPanX + panDx).coerceIn(-1f, 1f),
                        (initialPanY + panDy).coerceIn(-1f, 1f),
                    )
                    return true
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                draggingWidget = null
                draggingPhoto = false
                snappedCenterX = false
                parent?.requestDisallowInterceptTouchEvent(false)
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}
