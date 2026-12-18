package com.example.midideck

import android.media.midi.MidiDevice
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiManager
import android.media.midi.MidiOutputPort
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.UUID

private enum class ControlType { BUTTON, FADER }

private data class MidiControl(
    val id: String = UUID.randomUUID().toString(),
    val type: ControlType,
    val name: String,
    val channel: Int = 1,
    val number: Int,
    val value: Int = 127
)

private data class LoadedControls(val controls: List<MidiControl>, val hadError: Boolean)

class MainActivity : ComponentActivity() {
    private lateinit var midiManager: MidiManager
    private lateinit var midiController: UsbMidiController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        midiManager = getSystemService(MidiManager::class.java)
        midiController = UsbMidiController(midiManager)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    MidiDeckScreen(
                        midiManager = midiManager,
                        midiController = midiController,
                        preferences = getSharedPreferences("midi_deck", MODE_PRIVATE)
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        midiController.close()
        super.onDestroy()
    }
}

private class UsbMidiController(private val manager: MidiManager) {
    private var device: MidiDevice? = null
    private var output: MidiOutputPort? = null
    private var requestedDeviceId: Int? = null
    var statusMessage by mutableStateOf<String?>(null)
        private set

    fun connect(info: MidiDeviceInfo) {
        closeCurrent()
        requestedDeviceId = info.id
        statusMessage = "Connecting to ${deviceName(info)}…"
        manager.openDevice(info, { opened ->
            if (opened == null) {
                statusMessage = "Could not open ${deviceName(info)}"
            } else if (requestedDeviceId != info.id) {
                opened.close()
            } else if (opened.info.outputPortCount == 0) {
                opened.close()
                statusMessage = "${deviceName(info)} has no MIDI output port"
            } else {
                device = opened
                output = opened.openOutputPort(0)
                statusMessage = if (output == null) {
                    opened.close()
                    device = null
                    "Could not open a MIDI output port"
                } else {
                    "Connected to ${deviceName(info)}"
                }
            }
        }, Handler(Looper.getMainLooper()))
    }

    fun disconnect() {
        requestedDeviceId = null
        closeCurrent()
        statusMessage = "Disconnected"
    }

    fun send(status: Int, data1: Int, data2: Int) {
        val port = output ?: return
        try {
            port.send(byteArrayOf(status.toByte(), data1.toByte(), data2.toByte()), 0, 3)
        } catch (error: IOException) {
            statusMessage = "MIDI send failed: ${error.message ?: "I/O error"}"
        }
    }

    fun close() {
        requestedDeviceId = null
        closeCurrent()
    }

    private fun closeCurrent() {
        output?.close()
        output = null
        device?.close()
        device = null
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MidiDeckScreen(
    midiManager: MidiManager,
    midiController: UsbMidiController,
    preferences: android.content.SharedPreferences
) {
    val loadedControls = remember { loadControls(preferences) }
    val controls = remember {
        mutableStateListOf<MidiControl>().apply {
            addAll(loadedControls.controls)
            if (isEmpty()) {
                add(MidiControl(type = ControlType.BUTTON, name = "Button 1", number = 60))
                add(MidiControl(type = ControlType.FADER, name = "Fader 1", number = 1, value = 64))
            }
        }
    }
    var devices by remember { mutableStateOf(midiManager.devices.filter(::isUsbMidiDevice)) }
    var selectedDeviceId by rememberSaveable { mutableStateOf<Int?>(null) }
    var deviceMenuExpanded by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<MidiControl?>(null) }
    var addMenuExpanded by remember { mutableStateOf(false) }
    val connectionMessage = midiController.statusMessage

    DisposableEffect(midiManager) {
        val callback = object : MidiManager.DeviceCallback() {
            override fun onDeviceAdded(info: MidiDeviceInfo) {
                devices = midiManager.devices.filter(::isUsbMidiDevice)
            }

            override fun onDeviceRemoved(info: MidiDeviceInfo) {
                devices = midiManager.devices.filter(::isUsbMidiDevice)
                if (selectedDeviceId == info.id) {
                    selectedDeviceId = null
                    midiController.disconnect()
                }
            }
        }
        midiManager.registerDeviceCallback(callback, Handler(Looper.getMainLooper()))
        onDispose { midiManager.unregisterDeviceCallback(callback) }
    }

    fun save() = saveControls(preferences, controls)

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("MIDI Deck", style = MaterialTheme.typography.headlineMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { deviceMenuExpanded = true }) {
                Text(devices.firstOrNull { it.id == selectedDeviceId }?.let(::deviceName) ?: "Select USB MIDI")
            }
            DropdownMenu(expanded = deviceMenuExpanded, onDismissRequest = { deviceMenuExpanded = false }) {
                devices.forEach { info ->
                    DropdownMenuItem(
                        text = { Text(deviceName(info)) },
                        onClick = {
                            selectedDeviceId = info.id
                            midiController.connect(info)
                            deviceMenuExpanded = false
                        }
                    )
                }
                if (devices.isEmpty()) {
                    DropdownMenuItem(text = { Text("No USB MIDI outputs found") }, onClick = { deviceMenuExpanded = false })
                }
            }
            TextButton(onClick = {
                selectedDeviceId = null
                midiController.disconnect()
            }) { Text("Disconnect") }
        }
        Text(
            connectionMessage ?: "Connect your phone to a PC with USB MIDI gadget mode enabled.",
            style = MaterialTheme.typography.bodySmall
        )
        if (loadedControls.hadError) {
            Text("Saved controls were invalid; default controls are shown.", style = MaterialTheme.typography.bodySmall)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { addMenuExpanded = true }) { Text("Add control") }
            DropdownMenu(expanded = addMenuExpanded, onDismissRequest = { addMenuExpanded = false }) {
                DropdownMenuItem(text = { Text("Button") }, onClick = {
                    editing = MidiControl(type = ControlType.BUTTON, name = "Button", number = 60)
                    addMenuExpanded = false
                })
                DropdownMenuItem(text = { Text("Fader") }, onClick = {
                    editing = MidiControl(type = ControlType.FADER, name = "Fader", number = 1, value = 64)
                    addMenuExpanded = false
                })
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 140.dp),
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(controls, key = { it.id }) { control ->
                when (control.type) {
                    ControlType.BUTTON -> ButtonCard(
                        control = control,
                        onEdit = { editing = control },
                        onDelete = { controls.remove(control); save() },
                        onPress = { pressed ->
                            val velocity = if (pressed) control.value.coerceAtLeast(1) else 0
                            midiController.send(
                                (if (pressed) 0x90 else 0x80) + control.channel - 1,
                                control.number,
                                velocity
                            )
                        }
                    )
                    ControlType.FADER -> FaderCard(
                        control = control,
                        onEdit = { editing = control },
                        onDelete = { controls.remove(control); save() },
                        onValueChange = { value ->
                            val index = controls.indexOfFirst { it.id == control.id }
                            if (index >= 0) {
                                controls[index] = control.copy(value = value)
                                midiController.send(0xB0 + control.channel - 1, control.number, value)
                                save()
                            }
                        }
                    )
                }
            }
        }
    }

    editing?.let { control ->
        ControlEditor(
            control = control,
            onDismiss = { editing = null },
            onSave = { updated ->
                val index = controls.indexOfFirst { it.id == updated.id }
                if (index >= 0) controls[index] = updated else controls.add(updated)
                save()
                editing = null
            }
        )
    }
}

@Composable
private fun ButtonCard(
    control: MidiControl,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onPress: (Boolean) -> Unit
) {
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(control.name, style = MaterialTheme.typography.titleMedium)
            Text("Note ${control.number} · Ch ${control.channel}", style = MaterialTheme.typography.bodySmall)
            Button(
                onClick = {
                    onPress(true)
                    onPress(false)
                },
                modifier = Modifier.fillMaxWidth().pointerInput(control) {
                    detectTapGestures(onPress = {
                        onPress(true)
                        tryAwaitRelease()
                        onPress(false)
                    })
                }
            ) { Text("Hold") }
            CardActions(onEdit, onDelete)
        }
    }
}

@Composable
private fun FaderCard(
    control: MidiControl,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onValueChange: (Int) -> Unit
) {
    var sliderValue by remember(control.id, control.value) { mutableFloatStateOf(control.value.toFloat()) }
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(control.name, style = MaterialTheme.typography.titleMedium)
            Text("CC ${control.number} · Ch ${control.channel} · ${sliderValue.toInt()}", style = MaterialTheme.typography.bodySmall)
            Slider(
                value = sliderValue,
                onValueChange = {
                    sliderValue = it
                    onValueChange(it.toInt())
                },
                valueRange = 0f..127f
            )
            CardActions(onEdit, onDelete)
        }
    }
}

@Composable
private fun CardActions(onEdit: () -> Unit, onDelete: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = onEdit) { Text("Edit") }
        TextButton(onClick = onDelete) { Text("Remove") }
    }
}

@Composable
private fun ControlEditor(
    control: MidiControl,
    onDismiss: () -> Unit,
    onSave: (MidiControl) -> Unit
) {
    var name by remember(control.id) { mutableStateOf(control.name) }
    var channel by remember(control.id) { mutableStateOf(control.channel.toString()) }
    var number by remember(control.id) { mutableStateOf(control.number.toString()) }
    var value by remember(control.id) { mutableStateOf(control.value.toString()) }
    val valueIsValid = value.toIntOrNull()?.let { parsed ->
        if (control.type == ControlType.BUTTON) parsed in 1..127 else parsed in 0..127
    } == true
    val valid = name.isNotBlank() &&
        (channel.toIntOrNull()?.let { it in 1..16 } == true) &&
        (number.toIntOrNull()?.let { it in 0..127 } == true) &&
        valueIsValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (control.type == ControlType.BUTTON) "Edit button" else "Edit fader") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                NumberField("MIDI channel (1–16)", channel) { channel = it }
                NumberField(if (control.type == ControlType.BUTTON) "MIDI note (0–127)" else "CC number (0–127)", number) { number = it }
                if (control.type == ControlType.BUTTON) {
                    NumberField("Velocity (1–127)", value) { value = it }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSave(
                        control.copy(
                            name = name.trim(),
                            channel = channel.toInt(),
                            number = number.toInt(),
                            value = value.toInt()
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun NumberField(label: String, value: String, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { input -> if (input.all(Char::isDigit)) onValueChange(input) },
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true
    )
}

private fun isUsbMidiDevice(info: MidiDeviceInfo): Boolean =
    info.type == MidiDeviceInfo.TYPE_USB && info.outputPortCount > 0

private fun deviceName(info: MidiDeviceInfo): String =
    info.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: "USB MIDI device ${info.id}"

private fun saveControls(preferences: android.content.SharedPreferences, controls: List<MidiControl>) {
    val array = JSONArray()
    controls.forEach { control ->
        array.put(
            JSONObject()
                .put("id", control.id)
                .put("type", control.type.name)
                .put("name", control.name)
                .put("channel", control.channel)
                .put("number", control.number)
                .put("value", control.value)
        )
    }
    preferences.edit().putString("controls", array.toString()).apply()
}

private fun loadControls(preferences: android.content.SharedPreferences): LoadedControls {
    val json = preferences.getString("controls", null) ?: return LoadedControls(emptyList(), false)
    return try {
        val array = JSONArray(json)
        val controls = (0 until array.length()).map { index ->
            val item = array.getJSONObject(index)
            MidiControl(
                id = item.getString("id"),
                type = ControlType.valueOf(item.getString("type")),
                name = item.getString("name"),
                channel = item.getInt("channel").coerceIn(1, 16),
                number = item.getInt("number").coerceIn(0, 127),
                value = item.getInt("value").coerceIn(0, 127)
            )
        }
        LoadedControls(controls, false)
    } catch (_: JSONException) {
        LoadedControls(emptyList(), true)
    } catch (_: IllegalArgumentException) {
        LoadedControls(emptyList(), true)
    }
}
