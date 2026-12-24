// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 AuroraX Installer contributors
package com.rosan.installer.framework.autoclicker

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.rosan.installer.R
import com.rosan.installer.domain.autoclicker.AutoClickerController
import com.rosan.installer.domain.autoclicker.AutoClickerDefaults
import com.rosan.installer.domain.autoclicker.AutoClickerError
import com.rosan.installer.domain.autoclicker.AutoClickerState
import com.rosan.installer.domain.autoclicker.AutoClickerTargetType
import com.rosan.installer.domain.autoclicker.ClickPoint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import timber.log.Timber

class AutoClickerOverlayService : Service() {
    private val controller: AutoClickerController by inject()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var windowManager: WindowManager
    private var controlBarView: View? = null
    private var controlBarParams: WindowManager.LayoutParams? = null
    private var playPauseButton: TextView? = null
    private var addTapButton: TextView? = null
    private var addSwipeButton: TextView? = null
    private var removeButton: TextView? = null
    private var saveScriptButton: TextView? = null
    private var counterLabel: TextView? = null
    private var swipeConnectorView: SwipeConnectorView? = null
    private var swipeConnectorParams: WindowManager.LayoutParams? = null
    private var lastShownErrorKey: Pair<AutoClickerError, String?>? = null
    private var lastRenderedScriptId: String? = null

    private data class MarkerNode(
        val view: TextView,
        val params: WindowManager.LayoutParams,
    )

    private data class TargetMarkerHolder(
        val pointId: Int,
        val type: AutoClickerTargetType,
        val startNode: MarkerNode,
        val endNode: MarkerNode? = null,
    )

    private val markers = linkedMapOf<Int, TargetMarkerHolder>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_OVERLAY -> {
                controller.stopClicking()
                stopSelf()
                return START_NOT_STICKY
            }

            else -> {
                if (!Settings.canDrawOverlays(this)) {
                    Timber.w("Overlay permission missing; stopping AutoClickerOverlayService.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startAsForeground()
                ensureControlBarAdded()
                ensureInitialPoint()
                (controller as? AutoClickerControllerImpl)?.onOverlayStarted()
                observeControllerState()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        removeAllOverlayViews()
        (controller as? AutoClickerControllerImpl)?.onOverlayStopped()
        super.onDestroy()
    }

    private fun startAsForeground() {
        ensureNotificationChannel()
        val stopIntent = Intent(this, AutoClickerOverlayService::class.java).apply {
            action = ACTION_STOP_OVERLAY
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_logo)
            .setContentTitle(getString(R.string.autoclicker_notification_title))
            .setContentText(getString(R.string.autoclicker_notification_desc))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                0,
                getString(R.string.autoclicker_action_close_overlay),
                stopPendingIntent,
            )
            .build()

        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.autoclicker_title),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private var observing = false

    private fun observeControllerState() {
        if (observing) return
        observing = true
        serviceScope.launch {
            controller.state.collect { state ->
                renderState(state)
            }
        }
    }

    private fun ensureInitialPoint() {
        val currentConfig = controller.state.value.config
        if (currentConfig.points.isEmpty()) {
            val (screenWidth, screenHeight) = getRealDisplaySize(this)
            if (currentConfig.initialTargetType == AutoClickerTargetType.SWIPE) {
                val cx = (screenWidth / 2).coerceIn(dp(64), (screenWidth - dp(64)).coerceAtLeast(dp(64)))
                val startY = ((screenHeight * 0.62f).roundToInt())
                    .coerceIn(dp(120), (screenHeight - dp(96)).coerceAtLeast(dp(120)))
                val endY = ((screenHeight * 0.34f).roundToInt())
                    .coerceIn(dp(96), (screenHeight - dp(120)).coerceAtLeast(dp(96)))
                controller.addSwipePoint(
                    startX = cx,
                    startY = startY,
                    endX = cx,
                    endY = endY,
                )
            } else {
                controller.addPoint(
                    x = screenWidth / 2,
                    y = screenHeight / 2,
                )
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureControlBarAdded() {
        if (controlBarView != null) return

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val padH = dp(6)
            val padV = dp(8)
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(COLOR_BAR_BG)
                setStroke(dp(1), COLOR_BAR_STROKE)
            }
            elevation = dp(6).toFloat()
        }

        val dragHandle = TextView(this).apply {
            text = "≡"
            setTextColor(COLOR_TEXT_MUTED)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(24))
        }

        val playBtn = createCircleActionButton(label = "▶", bgColor = COLOR_PLAY_BG).apply {
            setOnClickListener { controller.toggleClicking() }
        }
        playPauseButton = playBtn

        val plusBtn = createCircleActionButton(label = "+", bgColor = COLOR_ACTION_BG).apply {
            setOnClickListener {
                val (screenWidth, screenHeight) = getRealDisplaySize(this@AutoClickerOverlayService)
                val count = controller.state.value.config.points.size
                val offset = dp(24) * (count % 5)
                val cx = ((screenWidth / 2) + offset).coerceIn(dp(48), (screenWidth - dp(48)).coerceAtLeast(dp(48)))
                val cy = ((screenHeight / 2) + offset).coerceIn(dp(96), (screenHeight - dp(96)).coerceAtLeast(dp(96)))
                controller.addPoint(cx, cy)
            }
        }
        addTapButton = plusBtn

        val swipeBtn = createCircleActionButton(label = "↗", bgColor = COLOR_SWIPE_ACTION_BG).apply {
            setOnClickListener {
                val (screenWidth, screenHeight) = getRealDisplaySize(this@AutoClickerOverlayService)
                val count = controller.state.value.config.points.size
                val xShift = dp(20) * (count % 4)
                val cx = ((screenWidth / 2) + xShift).coerceIn(dp(64), (screenWidth - dp(64)).coerceAtLeast(dp(64)))
                val startY = ((screenHeight * 0.62f).roundToInt())
                    .coerceIn(dp(120), (screenHeight - dp(96)).coerceAtLeast(dp(120)))
                val endY = ((screenHeight * 0.34f).roundToInt())
                    .coerceIn(dp(96), (screenHeight - dp(120)).coerceAtLeast(dp(96)))
                controller.addSwipePoint(
                    startX = cx,
                    startY = startY,
                    endX = cx,
                    endY = endY,
                )
            }
        }
        addSwipeButton = swipeBtn

        val minusBtn = createCircleActionButton(label = "−", bgColor = COLOR_ACTION_BG).apply {
            setOnClickListener { controller.removeLastPoint() }
        }
        removeButton = minusBtn

        val saveBtn = createCircleActionButton(label = "💾", bgColor = COLOR_SAVE_ACTION_BG).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setOnClickListener {
                val saved = controller.quickSaveCurrentScript()
                if (saved != null) {
                    Toast.makeText(
                        this@AutoClickerOverlayService,
                        getString(R.string.autoclicker_script_saved_toast, saved.name),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
        saveScriptButton = saveBtn

        val countText = TextView(this).apply {
            text = "0"
            setTextColor(COLOR_TEXT_PRIMARY)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(40), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4)
                bottomMargin = dp(4)
            }
        }
        counterLabel = countText

        val closeBtn = createCircleActionButton(label = "✕", bgColor = COLOR_CLOSE_BG).apply {
            setOnClickListener {
                controller.stopClicking()
                stopSelf()
            }
        }

        container.addView(dragHandle)
        container.addView(playBtn)
        container.addView(plusBtn)
        container.addView(swipeBtn)
        container.addView(minusBtn)
        container.addView(saveBtn)
        container.addView(countText)
        container.addView(closeBtn)

        val (_, screenHeight) = getRealDisplaySize(this)
        val params = createOverlayParams(
            width = WindowManager.LayoutParams.WRAP_CONTENT,
            height = WindowManager.LayoutParams.WRAP_CONTENT,
            touchable = true,
        ).apply {
            x = dp(12)
            y = screenHeight / 4
        }

        var initialX = 0
        var initialY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        dragHandle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - touchStartX).roundToInt()
                    params.y = initialY + (event.rawY - touchStartY).roundToInt()
                    safeUpdateViewLayout(container, params)
                    true
                }

                else -> false
            }
        }

        controlBarView = container
        controlBarParams = params
        try {
            windowManager.addView(container, params)
        } catch (e: Exception) {
            Timber.e(e, "Failed to attach AutoClicker control bar")
            stopSelf()
        }
    }

    private fun createCircleActionButton(label: String, bgColor: Int): TextView = TextView(this).apply {
        text = label
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(bgColor)
        }
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
            topMargin = dp(6)
        }
    }

    private fun renderState(state: AutoClickerState) {
        playPauseButton?.apply {
            text = if (state.isRunning) "⏸" else "▶"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (state.isRunning) COLOR_PAUSE_BG else COLOR_PLAY_BG)
            }
        }

        val canAdd = !state.isRunning && state.config.points.size < AutoClickerDefaults.MAX_POINTS
        addTapButton?.apply {
            isEnabled = canAdd
            alpha = if (canAdd) 1f else 0.4f
        }
        addSwipeButton?.apply {
            isEnabled = canAdd
            alpha = if (canAdd) 1f else 0.4f
        }

        val canRemove = !state.isRunning && state.config.points.size > 1
        removeButton?.apply {
            isEnabled = canRemove
            alpha = if (canRemove) 1f else 0.4f
        }

        val canSave = !state.isRunning && state.config.points.isNotEmpty()
        saveScriptButton?.apply {
            isEnabled = canSave
            alpha = if (canSave) 1f else 0.4f
        }

        counterLabel?.text = state.clickCount.toString()

        val error = state.lastError
        if (error == null) {
            lastShownErrorKey = null
        } else {
            val errorKey = error to state.lastErrorDetail
            if (errorKey != lastShownErrorKey) {
                lastShownErrorKey = errorKey
                showOverlayErrorToast(error, state.lastErrorDetail)
            }
        }

        if (state.activeScriptId != null && state.activeScriptId != lastRenderedScriptId) {
            lastRenderedScriptId = state.activeScriptId
            markers.values.forEach { holder ->
                safeRemoveView(holder.startNode.view)
                holder.endNode?.let { safeRemoveView(it.view) }
            }
            markers.clear()
        } else if (state.activeScriptId == null) {
            lastRenderedScriptId = null
        }

        syncSwipeConnector(state.config.points, state.isRunning, state.activePointIndex)
        syncMarkers(
            points = state.config.points,
            isRunning = state.isRunning,
            activePointIndex = state.activePointIndex,
        )
    }

    private fun showOverlayErrorToast(error: AutoClickerError, detail: String?) {
        val base = when (error) {
            AutoClickerError.OVERLAY_PERMISSION_DENIED -> getString(R.string.autoclicker_error_overlay)
            AutoClickerError.ROOT_PERMISSION_DENIED -> getString(R.string.autoclicker_error_root)
            AutoClickerError.NO_POINTS -> getString(R.string.autoclicker_error_no_points)
            AutoClickerError.ROOT_SHELL_FAILED -> getString(R.string.autoclicker_error_shell_failed)
        }
        val text = if (!detail.isNullOrBlank()) "$base ($detail)" else base
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    private fun syncSwipeConnector(
        points: List<ClickPoint>,
        isRunning: Boolean,
        activePointIndex: Int,
    ) {
        val hasSwipes = points.any { it.type == AutoClickerTargetType.SWIPE }
        if (!hasSwipes) {
            swipeConnectorView?.let { safeRemoveView(it) }
            swipeConnectorView = null
            swipeConnectorParams = null
            return
        }

        val connector = swipeConnectorView ?: SwipeConnectorView(this).also { view ->
            val params = createOverlayParams(
                width = WindowManager.LayoutParams.MATCH_PARENT,
                height = WindowManager.LayoutParams.MATCH_PARENT,
                touchable = false,
                windowAlpha = if (isRunning) 0f else CONNECTOR_PAUSED_ALPHA,
            )
            view.visibility = if (isRunning) View.GONE else View.VISIBLE
            try {
                windowManager.addView(view, params)
                swipeConnectorView = view
                swipeConnectorParams = params
            } catch (e: Exception) {
                Timber.e(e, "Failed to attach swipe connector overlay")
                return
            }
        }

        // Hide full-screen connector while running so Android 12+ InputDispatcher never blocks touches
        // due to untrusted overlay occlusion or FLAG_WINDOW_IS_OBSCURED.
        val desiredVisibility = if (isRunning) View.GONE else View.VISIBLE
        val desiredAlpha = if (isRunning) 0f else CONNECTOR_PAUSED_ALPHA
        var layoutChanged = false
        if (connector.visibility != desiredVisibility) {
            connector.visibility = desiredVisibility
            layoutChanged = true
        }
        swipeConnectorParams?.let { params ->
            if (params.alpha != desiredAlpha) {
                params.alpha = desiredAlpha
                layoutChanged = true
            }
            if (layoutChanged) {
                safeUpdateViewLayout(connector, params)
            }
        }
        if (!isRunning) {
            connector.updateSwipes(points = points, isRunning = false, activePointIndex = activePointIndex)
        }
    }

    private fun syncMarkers(
        points: List<ClickPoint>,
        isRunning: Boolean,
        activePointIndex: Int,
    ) {
        val currentIds = points.map { it.id }.toSet()
        val staleIds = markers.keys.filter { it !in currentIds }
        for (id in staleIds) {
            markers.remove(id)?.let { holder ->
                safeRemoveView(holder.startNode.view)
                holder.endNode?.let { safeRemoveView(it.view) }
            }
        }

        points.forEachIndexed { index, point ->
            val existing = markers[point.id]
            val holder = if (existing != null && existing.type == point.type) {
                existing
            } else {
                existing?.let {
                    safeRemoveView(it.startNode.view)
                    it.endNode?.let { end -> safeRemoveView(end.view) }
                    val _ = markers.remove(point.id)
                }
                addTargetMarkerHolder(point, index + 1) ?: return@forEachIndexed
            }

            val isActive = isRunning && index == activePointIndex
            val isSwipe = point.type == AutoClickerTargetType.SWIPE
            val displayNumber = index + 1

            holder.startNode.view.text = if (isSwipe) "${displayNumber}A" else displayNumber.toString()
            holder.startNode.view.alpha = if (isRunning) 0f else 0.95f
            holder.startNode.view.background = buildTargetRingDrawable(
                isActive = isActive,
                isRunning = isRunning,
                isSwipe = isSwipe,
                isSwipeEnd = false,
            )
            updateNodeRunningState(holder.startNode, isRunning = isRunning)

            holder.endNode?.let { endNode ->
                endNode.view.text = "${displayNumber}B"
                endNode.view.alpha = if (isRunning) 0f else 0.95f
                endNode.view.background = buildTargetRingDrawable(
                    isActive = isActive,
                    isRunning = isRunning,
                    isSwipe = true,
                    isSwipeEnd = true,
                )
                updateNodeRunningState(endNode, isRunning = isRunning)
            }
        }
    }

    private fun updateNodeRunningState(node: MarkerNode, isRunning: Boolean) {
        // Hide marker windows while running so injected touches hit the target app without occlusion.
        val desiredVisibility = if (isRunning) View.GONE else View.VISIBLE
        val desiredTouchable = !isRunning
        val desiredAlpha = if (isRunning) 0f else MARKER_PAUSED_ALPHA
        val currentlyTouchable = (node.params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) == 0

        var layoutChanged = false
        if (node.view.visibility != desiredVisibility) {
            node.view.visibility = desiredVisibility
            layoutChanged = true
        }
        if (desiredTouchable != currentlyTouchable) {
            node.params.flags = if (desiredTouchable) {
                node.params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            } else {
                node.params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            }
            layoutChanged = true
        }
        if (node.params.alpha != desiredAlpha) {
            node.params.alpha = desiredAlpha
            layoutChanged = true
        }
        if (layoutChanged) {
            safeUpdateViewLayout(node.view, node.params)
        }
    }

    private fun addTargetMarkerHolder(point: ClickPoint, displayNumber: Int): TargetMarkerHolder? {
        val isSwipe = point.type == AutoClickerTargetType.SWIPE
        val startNode = createMarkerNode(
            pointId = point.id,
            initialCenterX = point.x,
            initialCenterY = point.y,
            label = if (isSwipe) "${displayNumber}A" else displayNumber.toString(),
            isSwipe = isSwipe,
            isSwipeEnd = false,
        ) ?: return null

        val endNode = if (isSwipe) {
            createMarkerNode(
                pointId = point.id,
                initialCenterX = point.endX,
                initialCenterY = point.endY,
                label = "${displayNumber}B",
                isSwipe = true,
                isSwipeEnd = true,
            ) ?: run {
                safeRemoveView(startNode.view)
                return null
            }
        } else {
            null
        }

        return TargetMarkerHolder(
            pointId = point.id,
            type = point.type,
            startNode = startNode,
            endNode = endNode,
        ).also {
            markers[point.id] = it
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createMarkerNode(
        pointId: Int,
        initialCenterX: Int,
        initialCenterY: Int,
        label: String,
        isSwipe: Boolean,
        isSwipeEnd: Boolean,
    ): MarkerNode? {
        val running = controller.state.value.isRunning
        val sizePx = dp(TARGET_SIZE_DP)
        val marker = TextView(this).apply {
            text = label
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isSwipe) 12f else 14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = buildTargetRingDrawable(
                isActive = false,
                isRunning = running,
                isSwipe = isSwipe,
                isSwipeEnd = isSwipeEnd,
            )
            elevation = dp(4).toFloat()
            visibility = if (running) View.GONE else View.VISIBLE
        }

        val params = createOverlayParams(
            width = sizePx,
            height = sizePx,
            touchable = !running,
            windowAlpha = if (running) 0f else MARKER_PAUSED_ALPHA,
        ).apply {
            x = (initialCenterX - sizePx / 2).coerceAtLeast(0)
            y = (initialCenterY - sizePx / 2).coerceAtLeast(0)
        }

        var startX = 0
        var startY = 0
        var downRawX = 0f
        var downRawY = 0f
        var isDragging = false
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop

        marker.setOnTouchListener { v, event ->
            if (controller.state.value.isRunning) return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    isDragging = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).roundToInt()
                    val dy = (event.rawY - downRawY).roundToInt()
                    if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        params.x = startX + dx
                        params.y = startY + dy
                        safeUpdateViewLayout(v, params)
                        if (isSwipe) {
                            reportMarkerCenter(pointId, v, isSwipeEnd)
                        }
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (isDragging) {
                        reportMarkerCenter(pointId, v, isSwipeEnd)
                        val _ = v.post { reportMarkerCenter(pointId, v, isSwipeEnd) }
                    } else {
                        controller.togglePointType(pointId)
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    if (isDragging) {
                        reportMarkerCenter(pointId, v, isSwipeEnd)
                    }
                    true
                }

                else -> false
            }
        }

        return try {
            windowManager.addView(marker, params)
            val _ = marker.post { reportMarkerCenter(pointId, marker, isSwipeEnd) }
            MarkerNode(view = marker, params = params)
        } catch (e: Exception) {
            Timber.e(e, "Failed to attach target marker #$pointId (end=$isSwipeEnd)")
            null
        }
    }

    private fun reportMarkerCenter(pointId: Int, view: View, isSwipeEnd: Boolean) {
        if (!view.isAttachedToWindow || view.visibility != View.VISIBLE || view.width <= 0 || view.height <= 0) {
            return
        }
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        val centerX = loc[0] + (view.width / 2)
        val centerY = loc[1] + (view.height / 2)
        if (centerX > 0 || centerY > 0) {
            if (isSwipeEnd) {
                controller.updatePointEndPosition(pointId, centerX, centerY)
            } else {
                controller.updatePointPosition(pointId, centerX, centerY)
            }
        }
    }

    private fun buildTargetRingDrawable(
        isActive: Boolean,
        isRunning: Boolean,
        isSwipe: Boolean,
        isSwipeEnd: Boolean,
    ): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(
            when {
                isActive -> COLOR_TARGET_ACTIVE_FILL
                isSwipe && isSwipeEnd -> if (isRunning) COLOR_SWIPE_END_RUNNING_FILL else COLOR_SWIPE_END_IDLE_FILL
                isSwipe -> if (isRunning) COLOR_SWIPE_START_RUNNING_FILL else COLOR_SWIPE_START_IDLE_FILL
                isRunning -> COLOR_TARGET_RUNNING_FILL
                else -> COLOR_TARGET_IDLE_FILL
            },
        )
        setStroke(
            dp(3),
            when {
                isActive -> COLOR_TARGET_ACTIVE_STROKE
                isSwipe && isSwipeEnd -> COLOR_SWIPE_END_STROKE
                isSwipe -> COLOR_SWIPE_START_STROKE
                else -> COLOR_TARGET_IDLE_STROKE
            },
        )
    }

    private fun createOverlayParams(
        width: Int,
        height: Int,
        touchable: Boolean,
        windowAlpha: Float = 1f,
    ): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        return WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            alpha = windowAlpha
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun safeUpdateViewLayout(view: View, params: WindowManager.LayoutParams) {
        if (!view.isAttachedToWindow) return
        try {
            windowManager.updateViewLayout(view, params)
        } catch (e: Exception) {
            Timber.d(e, "Failed to update overlay layout")
        }
    }

    private fun safeRemoveView(view: View) {
        if (!view.isAttachedToWindow) return
        try {
            windowManager.removeView(view)
        } catch (e: Exception) {
            Timber.d(e, "Failed to remove overlay view")
        }
    }

    private fun removeAllOverlayViews() {
        swipeConnectorView?.let { safeRemoveView(it) }
        swipeConnectorView = null
        swipeConnectorParams = null
        lastShownErrorKey = null
        lastRenderedScriptId = null
        markers.values.forEach { holder ->
            safeRemoveView(holder.startNode.view)
            holder.endNode?.let { safeRemoveView(it.view) }
        }
        markers.clear()
        controlBarView?.let { safeRemoveView(it) }
        controlBarView = null
        controlBarParams = null
        playPauseButton = null
        addTapButton = null
        addSwipeButton = null
        removeButton = null
        saveScriptButton = null
        counterLabel = null
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).roundToInt()

    private class SwipeConnectorView(context: Context) : View(context) {
        private var points: List<ClickPoint> = emptyList()
        private var isRunning: Boolean = false
        private var activePointIndex: Int = -1
        private val screenOffset = IntArray(2)

        private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                3f,
                context.resources.displayMetrics,
            )
            strokeCap = Paint.Cap.ROUND
        }

        private val arrowLen = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            12f,
            context.resources.displayMetrics,
        )

        private val nodeRadius = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            (TARGET_SIZE_DP / 2f),
            context.resources.displayMetrics,
        )

        fun updateSwipes(points: List<ClickPoint>, isRunning: Boolean, activePointIndex: Int) {
            this.points = points
            this.isRunning = isRunning
            this.activePointIndex = activePointIndex
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            getLocationOnScreen(screenOffset)
            val offX = screenOffset[0].toFloat()
            val offY = screenOffset[1].toFloat()

            points.forEachIndexed { index, point ->
                if (point.type != AutoClickerTargetType.SWIPE) return@forEachIndexed
                val sx = point.x - offX
                val sy = point.y - offY
                val ex = point.endX - offX
                val ey = point.endY - offY

                val dx = ex - sx
                val dy = ey - sy
                val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
                if (dist < 4f) return@forEachIndexed

                val isActive = isRunning && index == activePointIndex
                linePaint.color = when {
                    isActive -> COLOR_TARGET_ACTIVE_STROKE
                    isRunning -> COLOR_SWIPE_LINE_RUNNING
                    else -> COLOR_SWIPE_LINE_IDLE
                }

                val ux = dx / dist
                val uy = dy / dist
                val pad = (nodeRadius * 0.85f).coerceAtMost(dist * 0.4f)
                val lineStartX = sx + ux * pad
                val lineStartY = sy + uy * pad
                val lineEndX = ex - ux * pad
                val lineEndY = ey - uy * pad

                canvas.drawLine(lineStartX, lineStartY, lineEndX, lineEndY, linePaint)

                val angle = atan2(dy.toDouble(), dx.toDouble())
                val spread = Math.toRadians(28.0)
                val x1 = lineEndX - (arrowLen * cos(angle - spread)).toFloat()
                val y1 = lineEndY - (arrowLen * sin(angle - spread)).toFloat()
                val x2 = lineEndX - (arrowLen * cos(angle + spread)).toFloat()
                val y2 = lineEndY - (arrowLen * sin(angle + spread)).toFloat()
                canvas.drawLine(lineEndX, lineEndY, x1, y1, linePaint)
                canvas.drawLine(lineEndX, lineEndY, x2, y2, linePaint)
            }
        }
    }

    companion object {
        const val ACTION_START_OVERLAY = "com.aurorax.installer.action.START_AUTOCLICKER_OVERLAY"
        const val ACTION_STOP_OVERLAY = "com.aurorax.installer.action.STOP_AUTOCLICKER_OVERLAY"
        private const val CHANNEL_ID = "aurorax_autoclicker_overlay"
        private const val NOTIFICATION_ID = 4721
        private const val TARGET_SIZE_DP = 48
        private const val CONNECTOR_PAUSED_ALPHA = 0.75f
        private const val MARKER_PAUSED_ALPHA = 0.78f

        private val COLOR_BAR_BG = Color.argb(232, 24, 28, 36)
        private val COLOR_BAR_STROKE = Color.argb(90, 255, 255, 255)
        private val COLOR_TEXT_PRIMARY = Color.WHITE
        private val COLOR_TEXT_MUTED = Color.argb(180, 255, 255, 255)
        private val COLOR_PLAY_BG = Color.rgb(33, 150, 243)
        private val COLOR_PAUSE_BG = Color.rgb(245, 158, 11)
        private val COLOR_ACTION_BG = Color.argb(220, 56, 65, 82)
        private val COLOR_SWIPE_ACTION_BG = Color.rgb(124, 58, 237)
        private val COLOR_SAVE_ACTION_BG = Color.rgb(16, 185, 129)
        private val COLOR_CLOSE_BG = Color.rgb(220, 53, 69)
        private val COLOR_TARGET_IDLE_FILL = Color.argb(120, 33, 150, 243)
        private val COLOR_TARGET_IDLE_STROKE = Color.rgb(66, 165, 245)
        private val COLOR_TARGET_RUNNING_FILL = Color.argb(72, 33, 150, 243)
        private val COLOR_TARGET_ACTIVE_FILL = Color.argb(165, 16, 185, 129)
        private val COLOR_TARGET_ACTIVE_STROKE = Color.rgb(52, 211, 153)
        private val COLOR_SWIPE_START_IDLE_FILL = Color.argb(145, 124, 58, 237)
        private val COLOR_SWIPE_START_RUNNING_FILL = Color.argb(80, 124, 58, 237)
        private val COLOR_SWIPE_START_STROKE = Color.rgb(167, 139, 250)
        private val COLOR_SWIPE_END_IDLE_FILL = Color.argb(145, 219, 39, 119)
        private val COLOR_SWIPE_END_RUNNING_FILL = Color.argb(80, 219, 39, 119)
        private val COLOR_SWIPE_END_STROKE = Color.rgb(244, 114, 182)
        private val COLOR_SWIPE_LINE_IDLE = Color.argb(210, 167, 139, 250)
        private val COLOR_SWIPE_LINE_RUNNING = Color.argb(115, 167, 139, 250)
    }
}
