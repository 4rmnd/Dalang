package app.remotetv

import android.util.Log

/**
 * Turns remote commands from the phone into key presses for the whole TV.
 *
 * An app cannot send keys to other apps, so everything goes through root: the key is written straight to the
 * box's own remote-control input device, so the system treats it exactly like a press on the real remote.
 * One root shell is kept open, so a key costs a single write.
 */
object RemoteInput {
    private const val TAG = "RemoteTV"
    private const val DEVICE = "/dev/input/event0" // "aml_keypad", the box's built-in remote

    // Name used by the phone page -> Linux key code. The box's remote device is "aml_keypad" (vendor 1, product 1),
    // so these are the codes /system/usr/keylayout/Vendor_0001_Product_0001.kl turns into the matching Android keys.
    private val KEYS = mapOf(
        "up" to 103, "down" to 108, "left" to 105, "right" to 106, "ok" to 97,
        "back" to 158, "enter" to 28, "del" to 189, "playpause" to 119,
        "sys_volup" to 115, "sys_voldown" to 114, "sys_mute" to 113,
    )

    // Typing: letters, digits and space as Linux key codes
    private val CHARS: Map<Char, Int> = buildMap {
        "qwertyuiop".forEachIndexed { i, c -> put(c, 16 + i) }
        "asdfghjkl".forEachIndexed { i, c -> put(c, 30 + i) }
        "zxcvbnm".forEachIndexed { i, c -> put(c, 44 + i) }
        "1234567890".forEachIndexed { i, c -> put(c, 2 + i) }
        put(' ', 57)
    }

    private var shell: Process? = null

    fun pressKey(name: String): Boolean {
        // The remote device has no Sleep key, so ask the system directly (runs in the background, takes about a second)
        if (name == "sys_sleep") return send("input keyevent 223 >/dev/null 2>&1 &")
        // This firmware ignores a synthetic Home key (even from adb), so open the home screen directly
        if (name == "sys_home") return send("am start -a android.intent.action.MAIN -c android.intent.category.HOME >/dev/null 2>&1 &")
        // Long press on OK: key down, hold about a second (the kernel auto-repeats it, like a real remote), key up
        if (name == "ok_hold") {
            val code = KEYS["ok"] ?: return false
            val ok = send("printf '${rawKeyEvent(code, 1)}' > $DEVICE")
            Thread {
                try { Thread.sleep(HOLD_MS) } catch (_: InterruptedException) {}
                send("printf '${rawKeyEvent(code, 0)}' > $DEVICE")
            }.start()
            return ok
        }
        val code = KEYS[name] ?: return false
        return send("printf '${rawKeyPress(code)}' > $DEVICE")
    }

    fun typeText(text: String) {
        val codes = text.lowercase().mapNotNull { CHARS[it] }
        if (codes.isNotEmpty()) send("printf '${codes.joinToString("") { rawKeyPress(it) }}' > $DEVICE")
    }

    @Synchronized
    private fun send(command: String): Boolean = try {
        val p = shell?.takeIf { alive(it) } ?: Runtime.getRuntime().exec("su").also { shell = it }
        p.outputStream.write((command + "\n").toByteArray())
        p.outputStream.flush()
        true
    } catch (e: Exception) {
        Log.w(TAG, "Root shell write failed: ${e.message}")
        shell?.destroy()
        shell = null
        false
    }

    private fun alive(p: Process): Boolean = try { p.exitValue(); false } catch (e: IllegalThreadStateException) { true }

    private const val HOLD_MS = 1100L

    // One key transition (value 1 = down, 0 = up) followed by a sync event
    private fun rawKeyEvent(linuxCode: Int, value: Int): String {
        fun bytes(vararg b: Int) = b.joinToString("") { "\\%03o".format(it) }
        val time = bytes(0, 0, 0, 0, 0, 0, 0, 0)
        fun event(type: Int, code: Int, v: Int) = time + bytes(type, 0, code and 0xff, code shr 8, v, 0, 0, 0)
        return event(1, linuxCode, value) + event(0, 0, 0)
    }

    // Press + release as two raw input_event structs (8 bytes time, type, code, value), each followed by a sync event
    private fun rawKeyPress(linuxCode: Int): String {
        fun bytes(vararg b: Int) = b.joinToString("") { "\\%03o".format(it) }
        val time = bytes(0, 0, 0, 0, 0, 0, 0, 0)
        fun event(type: Int, code: Int, value: Int) = time + bytes(type, 0, code and 0xff, code shr 8, value, 0, 0, 0)
        val syn = event(0, 0, 0)
        return event(1, linuxCode, 1) + syn + event(1, linuxCode, 0) + syn
    }
}
