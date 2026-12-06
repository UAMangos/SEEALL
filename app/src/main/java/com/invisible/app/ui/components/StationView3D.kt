package com.invisible.app.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.SideEffect
import com.google.android.filament.Camera
import com.google.android.filament.View
import dev.romainguy.kotlin.math.Float3
import io.github.sceneview.SceneView
import io.github.sceneview.SurfaceType
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberEnvironment
import io.github.sceneview.rememberEnvironmentLoader
import io.github.sceneview.rememberMainLightNode
import io.github.sceneview.rememberModelInstance
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.rememberView
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * Раскладка станции на экране. Все числа в одном месте: если станцию нужно сдвинуть, увеличить или
 * уменьшить, меняются только они. Камера смотрит чуть сверху (PITCH_DEG), поэтому кольца видны эллипсами,
 * а ось станции остаётся строго вертикальной (она лежит в вертикальной плоскости камеры).
 *
 * Вид (SceneView) шире экрана (VIEW_W_FRAC) и сдвинут так, чтобы ось станции стояла на AXIS_X_FRAC ширины:
 * часть вида за правым краем просто обрезается окном.
 */
object StationLayout {
    /** Высота вида в долях высоты экрана (вид прижат к верху). Это главный «размер» станции. */
    const val VIEW_H_FRAC = 0.23f
    /** Ширина вида в долях ширины экрана. */
    const val VIEW_W_FRAC = 1.30f
    /** Где стоит ось станции по горизонтали, доли ширины экрана. */
    const val AXIS_X_FRAC = 0.76f

    /**
     * Во сколько раз вид рисуется крупнее, чем показывается в покое: станция подлетает к экрану до 1.5×, и при таком
     * запасе пикселей увеличение не размывает кольца (в покое картинка, наоборот, сжимается и выглядит чётче).
     */
    const val RENDER_SCALE = 1.5f

    const val FOV_DEG = 45.0
    const val PITCH_DEG = 20f
    private const val DIST = 3.8f
    private const val TARGET_Y = 0.05f

    /** Высота (в единицах модели) точки причала под станцией, куда садится спутник. */
    const val DOCK_MODEL_Y = -1.80f
    /** Высота зелёного маячка на шпиле. */
    const val BEACON_MODEL_Y = 1.06f
    /** Высота красного маячка на нижнем стержне под кольцами. */
    const val RED_BEACON_MODEL_Y = -1.50f

    fun cameraPosition(): Position {
        val th = Math.toRadians(PITCH_DEG.toDouble())
        return Position(0f, TARGET_Y + DIST * sin(th).toFloat(), DIST * cos(th).toFloat())
    }

    /** Экранная координата Y (пиксели) точки оси станции на высоте [modelY] при высоте экрана [screenH]. */
    fun screenY(modelY: Float, screenH: Float): Float {
        val th = Math.toRadians(PITCH_DEG.toDouble())
        val cy = TARGET_Y + DIST * sin(th)
        val cz = DIST * cos(th)
        val vy = modelY - cy
        val vz = -cz
        // d — глубина точки вдоль взгляда камеры, up — её высота в кадре камеры
        val d = vy * (-sin(th)) + vz * (-cos(th))
        val up = vy * cos(th) + vz * (-sin(th))
        val ndc = up / (d * tan(Math.toRadians(FOV_DEG / 2.0)))
        return (screenH * VIEW_H_FRAC * (0.5 - 0.5 * ndc)).toFloat()
    }
}

/**
 * 3D-станция из assets (station_*.glb) на прозрачном фоне. Корпус стоит на месте, три кольца вращаются
 * вокруг вертикальной оси (среднее в обратную сторону); сверху шпиль с пульсирующим зелёным маячком,
 * снизу короткий стержень с пульсирующим красным.
 *
 * [clock] — секунды (общие часы экрана), [beacon] — 0 спутник на базе, 1 вылетел, [alpha] — прозрачность вида,
 * [slide] — сдвиг станции вправо в ширинах экрана: 0 — на месте, 1 — за правым краем (станция прилетает и улетает).
 * [scale] — масштаб вида: станция «приплывает из глубины» (мало → 1.5, у самого экрана) и «уходит вдаль» вокруг своей оси.
 * [lift] — сдвиг вниз в долях высоты экрана (при подлёте к экрану станция опускается от верхнего края), [yaw] — проворот
 * всей станции вокруг вертикальной оси, градусы (поверх собственного вращения колец).
 */
@Composable
fun StationView3D(
    clock: () -> Float,
    beacon: () -> Float,
    alpha: () -> Float,
    modifier: Modifier = Modifier,
    slide: () -> Float = { 0f },
    scale: () -> Float = { 1f },
    lift: () -> Float = { 0f },
    yaw: () -> Float = { 0f }
) {
    BoxWithConstraints(modifier = modifier) {
        val rs = StationLayout.RENDER_SCALE
        val viewW = maxWidth * StationLayout.VIEW_W_FRAC * rs
        val viewH = maxHeight * StationLayout.VIEW_H_FRAC * rs
        val aspect = viewW.value / viewH.value

        val engine = rememberEngine()
        val modelLoader = rememberModelLoader(engine)
        val view = rememberView(engine)
        // аппаратный Bloom Filament: сияют только по-настоящему яркие (emissive 3.4–6, HDR) неоновые сегменты колец, их микро-диоды и маячки
        SideEffect {
            view.bloomOptions = View.BloomOptions().apply {
                enabled = true
                threshold = true
                strength = 0.45f
                resolution = 384
                levels = 7
                blendMode = View.BloomOptions.BlendMode.ADD
            }
        }
        val environmentLoader = rememberEnvironmentLoader(engine)
        val cameraNode = rememberCameraNode(engine) {
            position = StationLayout.cameraPosition()
            rotation = Rotation(x = -StationLayout.PITCH_DEG)
        }

        val body = rememberModelInstance(modelLoader, "station_body.glb")
        val ring1 = rememberModelInstance(modelLoader, "station_ring1.glb")
        val ring2 = rememberModelInstance(modelLoader, "station_ring2.glb")
        val ring3 = rememberModelInstance(modelLoader, "station_ring3.glb")
        val beaconG = rememberModelInstance(modelLoader, "station_beacon_g.glb")
        val beaconR = rememberModelInstance(modelLoader, "station_beacon_r.glb")

        SceneView(
            modifier = Modifier
                .wrapContentSize(align = Alignment.TopStart, unbounded = true)
                .offset(x = maxWidth * StationLayout.AXIS_X_FRAC - viewW / 2f)
                .size(viewW, viewH)
                .graphicsLayer {
                    this.alpha = alpha().coerceIn(0f, 1f)
                    // вид нарисован в RENDER_SCALE раз крупнее и сжат обратно; масштаб считается вокруг оси станции (верх вида),
                    // а сдвиг по высоте возвращает центр масштабирования на середину «обычного» вида, как рисуют огни на Canvas
                    val sc = scale().coerceIn(0.05f, 1.5f)
                    this.transformOrigin = TransformOrigin(0.5f, 0f)
                    this.scaleX = sc / rs
                    this.scaleY = sc / rs
                    val viewH0 = size.height / rs
                    val screenW = size.width / (rs * StationLayout.VIEW_W_FRAC)
                    val screenH = viewH0 / StationLayout.VIEW_H_FRAC
                    this.translationX = slide() * screenW
                    this.translationY = viewH0 * 0.5f * (1f - sc) + lift() * screenH
                },
            engine = engine,
            view = view,
            modelLoader = modelLoader,
            environmentLoader = environmentLoader,
            environment = rememberEnvironment(environmentLoader, isOpaque = false),
            cameraNode = cameraNode,
            mainLightNode = rememberMainLightNode(engine),
            cameraManipulator = null,
            isOpaque = false,
            surfaceType = SurfaceType.TextureSurface,
            onFrame = {
                cameraNode.position = StationLayout.cameraPosition()
                cameraNode.rotation = Rotation(x = -StationLayout.PITCH_DEG)
                cameraNode.setProjection(
                    fovInDegrees = StationLayout.FOV_DEG,
                    aspect = aspect.toDouble(),
                    near = 0.05,
                    far = 50.0,
                    direction = Camera.Fov.VERTICAL
                )
            }
        ) {
            val t = clock()
            val b = beacon()
            val yw = yaw()

            // корпус: тёмно-титановый ярусный диск с иллюминаторами, шпиль и нижний стержень (без батарей и тарелки; лучей станция не выпускает)
            body?.let { ModelNode(modelInstance = it, autoAnimate = false, rotation = Rotation(y = yw % 360f)) }

            // кольца: вращение вокруг вертикальной оси, среднее — в другую сторону
            ring1?.let { ModelNode(modelInstance = it, autoAnimate = false, rotation = Rotation(y = (t * 24f + yw) % 360f)) }
            ring2?.let { ModelNode(modelInstance = it, autoAnimate = false, rotation = Rotation(y = (-t * 16f + yw) % 360f)) }
            ring3?.let { ModelNode(modelInstance = it, autoAnimate = false, rotation = Rotation(y = (t * 32f + yw) % 360f)) }

            // маячки светят всегда и плавно пульсируют размером: зелёный сверху (ровно), красный на нижнем стержне
            // (чаще, пока помощники вылетели). Геометрия маячков смещена в ноль, поэтому позиция задаётся узлом.
            val gp = 0.5f + 0.5f * sin(t * 2.4f)
            val gs = 0.80f + 0.55f * gp
            beaconG?.let {
                ModelNode(
                    modelInstance = it,
                    autoAnimate = false,
                    position = Position(0f, StationLayout.BEACON_MODEL_Y, 0f),
                    scale = Float3(gs, gs, gs)
                )
            }
            val rp = 0.5f + 0.5f * sin(t * (if (b >= 0.5f) 7f else 3.0f) + 1f)
            val rs = 0.70f + 0.65f * rp
            beaconR?.let {
                ModelNode(
                    modelInstance = it,
                    autoAnimate = false,
                    position = Position(0f, StationLayout.RED_BEACON_MODEL_Y, 0f),
                    scale = Float3(rs, rs, rs)
                )
            }
        }
    }
}
