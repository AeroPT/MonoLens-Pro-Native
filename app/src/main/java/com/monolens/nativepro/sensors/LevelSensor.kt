package com.monolens.nativepro.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.OrientationEventListener
import com.monolens.nativepro.model.LevelOrientation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.atan2
import kotlin.math.sqrt

class LevelSensor(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val _orientation = MutableStateFlow(LevelOrientation())
    val orientation: StateFlow<LevelOrientation> = _orientation.asStateFlow()

    private var smoothedRoll = 0f
    private var smoothedPitch = 0f

    @Volatile
    private var currentDeviceRotDeg = 0

    private var accelRegistered = false
    private var orientListenerEnabled = false

    private val orientationListener = object : OrientationEventListener(context) {
        override fun onOrientationChanged(orientation: Int) {
            if (orientation == ORIENTATION_UNKNOWN) return
            val next = snapWithHysteresis(orientation, currentDeviceRotDeg)
            if (next != currentDeviceRotDeg) {
                currentDeviceRotDeg = next
                _orientation.value = _orientation.value.copy(deviceRotationDeg = next)
            }
        }
    }

    fun start(enableAccelerometer: Boolean = true) {
        if (!orientListenerEnabled && orientationListener.canDetectOrientation()) {
            orientationListener.enable()
            orientListenerEnabled = true
        }
        if (enableAccelerometer && !accelRegistered) {
            val sm = sensorManager ?: return
            val sensor = accelSensor ?: return
            sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
            accelRegistered = true
        } else if (!enableAccelerometer && accelRegistered) {
            sensorManager?.unregisterListener(this)
            accelRegistered = false
        }
    }

    fun stop() {
        if (accelRegistered) {
            sensorManager?.unregisterListener(this)
            accelRegistered = false
        }
        if (orientListenerEnabled) {
            orientationListener.disable()
            orientListenerEnabled = false
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val gx = event.values[0]
        val gy = event.values[1]
        val gz = event.values[2]

        // Rotate phone-space gravity into the current holding orientation (0, 90, 180, 270 display-equiv)
        val vx: Float
        val vy: Float
        when (currentDeviceRotDeg) {
            90 -> {
                vx = -gy
                vy = gx
            }
            180 -> {
                vx = -gx
                vy = -gy
            }
            270 -> {
                vx = gy
                vy = -gx
            }
            else -> {
                vx = gx
                vy = gy
            }
        }

        val normXY = sqrt(vx * vx + vy * vy)

        // Pitch around horizontal axis: 0° when upright facing horizon, +down / -up
        val rawPitchDeg = Math.toDegrees(atan2(gz.toDouble(), normXY.toDouble())).toFloat()
        smoothedPitch += (rawPitchDeg - smoothedPitch) * 0.18f

        // Roll around optical axis: ignore jitter when device is nearly flat (normXY < 2.0)
        if (normXY >= 2.0f) {
            val rawRollDeg = Math.toDegrees(atan2(vx.toDouble(), vy.toDouble())).toFloat()
            val wrappedRoll = when {
                rawRollDeg > 90f -> rawRollDeg - 180f
                rawRollDeg < -90f -> rawRollDeg + 180f
                else -> rawRollDeg
            }
            smoothedRoll += (wrappedRoll - smoothedRoll) * 0.18f
        }

        _orientation.value = LevelOrientation(
            rollDegrees = smoothedRoll,
            pitchDegrees = smoothedPitch,
            deviceRotationDeg = currentDeviceRotDeg
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun snapWithHysteresis(rawDeg: Int, currentDisplayEquiv: Int): Int {
        // OrientationEventListener: 0 = portrait, 90 = top-right (Display.ROTATION_270),
        // 180 = upside-down, 270 = top-left (Display.ROTATION_90)
        val currentRawCenter = when (currentDisplayEquiv) {
            90 -> 270
            180 -> 180
            270 -> 90
            else -> 0
        }
        val diffFromCurrent = kotlin.math.abs(((rawDeg - currentRawCenter + 540) % 360) - 180)
        if (diffFromCurrent <= 58) return currentDisplayEquiv

        return when {
            rawDeg >= 315 || rawDeg < 45 -> 0
            rawDeg in 45 until 135 -> 270
            rawDeg in 135 until 225 -> 180
            else -> 90
        }
    }
}
