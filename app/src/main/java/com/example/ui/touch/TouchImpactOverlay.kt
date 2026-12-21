package com.example.ui.touch

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.TouchEffectConfig
import kotlin.math.hypot

@Stable
class TouchImpactController(
    initialConfig: TouchEffectConfig = TouchEffectConfig(),
    initialReducedMotion: Boolean = false
) {
    var config: TouchEffectConfig by mutableStateOf(initialConfig)
    var reducedMotion: Boolean by mutableStateOf(initialReducedMotion)

    private var nextId = 1L
    private var lastFrameNanos: Long = System.nanoTime()
    private val heldPointerToImpactId = HashMap<Long, Long>()
    private val heldPointerPos = HashMap<Long, Offset>()

    val impacts = mutableStateListOf<TouchImpactInstance>()
    val frameTickNanos = mutableLongStateOf(lastFrameNanos)

    fun spawn(
        position: Offset,
        isDragTrail: Boolean = false,
        overrideConfig: TouchEffectConfig? = null,
        holdPointerId: Long? = null
    ) {
        val activeConfig = overrideConfig ?: config
        val now = System.nanoTime()
        val id = nextId++
        val created = TouchImpactEngine.createImpact(
            id = id,
            xPx = position.x,
            yPx = position.y,
            config = activeConfig,
            startNanos = now,
            reducedMotion = reducedMotion,
            isDragTrail = isDragTrail,
            isHeld = holdPointerId != null
        ) ?: return

        if (holdPointerId != null) {
            heldPointerToImpactId[holdPointerId] = id
            heldPointerPos[holdPointerId] = position
        }

        val pruned = TouchImpactEngine.pruneExpired(impacts, now, TouchImpactEngine.MAX_ACTIVE_IMPACTS - 1)
        impacts.clear()
        impacts.addAll(pruned)
        impacts.add(created)
        lastFrameNanos = now
        frameTickNanos.longValue = now
    }

    fun moveHold(pointerId: Long, position: Offset) {
        if (pointerId in heldPointerToImpactId) {
            heldPointerPos[pointerId] = position
        }
    }

    fun releaseHold(pointerId: Long) {
        val impactId = heldPointerToImpactId.remove(pointerId) ?: return
        heldPointerPos.remove(pointerId)
        val now = System.nanoTime()
        val idx = impacts.indexOfFirst { it.id == impactId }
        if (idx >= 0) {
            impacts[idx] = TouchImpactEngine.releaseHeldSpark(impacts[idx], now)
        }
        frameTickNanos.longValue = now
    }

    fun step(nowNanos: Long) {
        lastFrameNanos = nowNanos
        // Grow and crackle any held sparks up to 3x size
        if (heldPointerToImpactId.isNotEmpty()) {
            for ((pid, impactId) in heldPointerToImpactId) {
                val idx = impacts.indexOfFirst { it.id == impactId }
                if (idx >= 0) {
                    val existing = impacts[idx]
                    val pos = heldPointerPos[pid] ?: Offset(existing.xPx, existing.yPx)
                    impacts[idx] = TouchImpactEngine.updateHeldSpark(existing, pos.x, pos.y, nowNanos)
                }
            }
        }
        val alive = TouchImpactEngine.pruneExpired(impacts, nowNanos, TouchImpactEngine.MAX_ACTIVE_IMPACTS)
        if (alive.size != impacts.size) {
            impacts.clear()
            impacts.addAll(alive)
        }
        frameTickNanos.longValue = nowNanos
    }

    fun clear() {
        heldPointerToImpactId.clear()
        heldPointerPos.clear()
        impacts.clear()
    }
}

val LocalTouchImpactController = compositionLocalOf<TouchImpactController?> { null }

/**
 * Reusable global touch impact wrapper that observes pointer events in
 * [PointerEventPass.Initial] WITHOUT consuming them, so every click, switch,
 * slider, scroll, swipe, and navigation gesture continues to work identically.
 *
 * Holding a finger grows the Electric Spark smoothly up to 3x base size until released.
 */
@Composable
fun TouchImpactHost(
    config: TouchEffectConfig,
    modifier: Modifier = Modifier,
    allowDragTrail: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val controller = remember {
        TouchImpactController(
            initialConfig = config,
            initialReducedMotion = isDeviceReducedMotionEnabled(context)
        )
    }

    LaunchedEffect(config) {
        controller.config = config
        if (!config.isActive) controller.clear()
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val reduce = isDeviceReducedMotionEnabled(context)
                controller.reducedMotion = reduce
                if (reduce) controller.clear()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Frame animation loop runs strictly while active impacts exist (0 FPS when idle)
    LaunchedEffect(controller.impacts.isNotEmpty()) {
        if (!controller.impacts.isNotEmpty()) return@LaunchedEffect
        while (controller.impacts.isNotEmpty()) {
            val now = withFrameNanos { System.nanoTime() }
            controller.step(now)
        }
    }

    val currentAllowDrag by rememberUpdatedState(allowDragTrail)
    val minDragPx = with(density) { TouchImpactEngine.DRAG_MIN_DISTANCE_DP.dp.toPx() }

    CompositionLocalProvider(LocalTouchImpactController provides controller) {
        Box(
            modifier = modifier.pointerInput(controller) {
                val lastDragPos = HashMap<Long, Offset>()
                val lastDragTime = HashMap<Long, Long>()

                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val nowMs = System.currentTimeMillis()
                        for (change in event.changes) {
                            val pid = change.id.value
                            if (change.pressed && !change.previousPressed) {
                                // Start a held Electric Spark that grows up to 3x while finger stays down
                                controller.spawn(change.position, isDragTrail = false, holdPointerId = pid)
                                lastDragPos[pid] = change.position
                                lastDragTime[pid] = nowMs
                            } else if (change.pressed && change.previousPressed) {
                                controller.moveHold(pid, change.position)
                                if (currentAllowDrag) {
                                    val prevPos = lastDragPos[pid]
                                    val prevMs = lastDragTime[pid] ?: 0L
                                    if (prevPos != null &&
                                        (nowMs - prevMs) >= TouchImpactEngine.DRAG_THROTTLE_MS
                                    ) {
                                        val dist = hypot(
                                            change.position.x - prevPos.x,
                                            change.position.y - prevPos.y
                                        )
                                        if (dist >= minDragPx) {
                                            controller.spawn(change.position, isDragTrail = true)
                                            lastDragPos[pid] = change.position
                                            lastDragTime[pid] = nowMs
                                        }
                                    }
                                }
                            } else if (!change.pressed) {
                                controller.releaseHold(pid)
                                lastDragPos.remove(pid)
                                lastDragTime.remove(pid)
                            }
                        }
                    }
                }
            }
        ) {
            content()

            Canvas(modifier = Modifier.matchParentSize()) {
                val now = controller.frameTickNanos.longValue
                val snapshot = controller.impacts
                for (i in 0 until snapshot.size) {
                    val impact = snapshot[i]
                    val p = TouchImpactEngine.progressAt(impact, now)
                    if (p in 0f..1f) {
                        drawTouchImpact(impact, p)
                    }
                }
            }
        }
    }
}
