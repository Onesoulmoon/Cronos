package com.chronos

import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import com.chronos.telemetry.ControllerDetect
import com.chronos.telemetry.ControllerInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Watches for game controllers being connected or removed (Bluetooth or USB) and classifies them. */
class ControllerMonitor(ctx: Context) : InputManager.InputDeviceListener {
    private val manager = ctx.getSystemService(Context.INPUT_SERVICE) as InputManager
    private val _devices = MutableStateFlow(scan())
    val devices: StateFlow<List<ControllerInfo>> = _devices.asStateFlow()

    init { manager.registerInputDeviceListener(this, Handler(Looper.getMainLooper())) }

    private fun scan(): List<ControllerInfo> = InputDevice.getDeviceIds().toList().mapNotNull { id ->
        val d = InputDevice.getDevice(id) ?: return@mapNotNull null
        if (!isGamepad(d)) return@mapNotNull null
        val name = d.name ?: "Controller"
        ControllerInfo(d.id, name, d.vendorId, d.productId, ControllerDetect.kindOf(d.vendorId, d.productId, name))
    }

    private fun isGamepad(d: InputDevice): Boolean {
        if (d.isVirtual) return false
        val s = d.sources
        return (s and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD || (s and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    }

    private fun refresh() { _devices.value = scan() }
    override fun onInputDeviceAdded(deviceId: Int) = refresh()
    override fun onInputDeviceRemoved(deviceId: Int) = refresh()
    override fun onInputDeviceChanged(deviceId: Int) = refresh()
}
