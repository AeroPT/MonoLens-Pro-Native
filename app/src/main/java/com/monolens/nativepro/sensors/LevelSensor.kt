package com.monolens.nativepro.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.atan2
import kotlin.math.sqrt

class LevelSensor(context: Context) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val _rollDegrees = MutableStateFlow(0f)
    val rollDegrees: StateFlow<Float> = _rollDegrees.asStateFlow()

    private var smoothedDeg = 0f

    fun start() {
        val sm = sensorManager ?: return
        val sensor = accelSensor ?: return
        sm.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val gx = event.values[0]
        val gy = event.values[1]
        val gz = event.values[2]
        // When device is nearly upright, roll angle around optical axis:
        val normXY = sqrt(gx * gx + gy * gy)
        if (normXY < 2.0f && kotlin.math.abs(gz) > 8.5f) {
            return // Ignore when device lies completely flat on table
        }
        val rawDeg = Math.toDegrees(atan2(gx.toDouble(), gy.toDouble())).toFloat()
        val wrapped = when {
            rawDeg > 90f -> rawDeg - 180f
            rawDeg < -90f -> rawDeg + 180f
            else -> rawDeg
        }
        smoothedDeg += (wrapped - smoothedDeg) * 0.22f
        _rollDegrees.value = smoothedDeg
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
