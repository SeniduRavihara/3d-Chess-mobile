package com.chess3d.app

import android.annotation.SuppressLint
import android.content.Context
import android.opengl.GLSurfaceView
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import com.chess3d.engine.ChessModel
import kotlin.math.PI

/** The 3D board: drag to orbit, pinch to zoom, tap to play. */
@SuppressLint("ViewConstructor")
class Board3DView(context: Context, private val onTap: (List<Int>) -> Unit) : GLSurfaceView(context) {
    private val renderer = BoardRenderer({ ChessModel.parse(context.assets.open("chess_board.glb").use { it.readBytes() }) }, ::requestRender)
    private var flipped: Boolean? = null

    private val scale = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            renderer.camera = renderer.camera.pinch(detector.scaleFactor)
            requestRender()
            return true
        }
    })
    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (e2.pointerCount > 1 || scale.isInProgress) return false
            val turn = PI.toFloat() / width
            renderer.camera = renderer.camera.drag(-distanceX * turn, -distanceY * turn)
            requestRender()
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val position = renderer.scene?.position ?: return false
            onTap(renderer.camera.pick(e.x / width * 2 - 1, 1 - e.y / height * 2, position))
            return true
        }
    }).apply { setIsLongpressEnabled(false) }

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(AntialiasedConfig())
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun show(ui: UiState) {
        renderer.scene = Scene(ui.position, ui.lastMove, ui.selected, ui.targets, ui.animate)
        if (flipped != ui.flipped) {
            flipped = ui.flipped
            renderer.camera = renderer.camera.copy(yaw = if (ui.flipped) PI.toFloat() else 0f)
        }
        requestRender()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (h > 0) renderer.camera = renderer.camera.copy(aspect = w.toFloat() / h)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        scale.onTouchEvent(event)
        gestures.onTouchEvent(event)
        return true
    }
}
