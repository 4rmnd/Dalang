package app.remotetv

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.security.SecureRandom

/**
 * Pairing state shared by the TV screen and the server.
 *
 * The PIN on the TV is only for pairing a phone. It changes after every successful pairing and every few minutes,
 * and a phone can only pair while the Remote HP screen is open on the TV (so nobody can guess it from afar).
 * A paired phone gets a long random token and needs no PIN afterwards, so a changing PIN never locks it out.
 */
object Pairing {
    const val CODE_LIFETIME_MS = 2 * 60 * 1000L
    private const val MAX_PHONES = 8
    private val random = SecureRandom()
    private val main = Handler(Looper.getMainLooper())

    @Volatile var code: String = newCode()
        private set
    @Volatile var open = false // true while the Remote HP screen is visible on the TV
    @Volatile var onChange: (() -> Unit)? = null

    private var tokens: MutableList<String>? = null

    private fun newCode() = "%06d".format(random.nextInt(1_000_000))

    @Synchronized fun rotate() {
        code = newCode()
        main.post { onChange?.invoke() }
    }

    @Synchronized private fun load(context: Context): MutableList<String> =
        tokens ?: (context.getSharedPreferences("remote", Context.MODE_PRIVATE).getString("tokens", "") ?: "")
            .split(',').filter { it.isNotEmpty() }.toMutableList().also { tokens = it }

    private fun save(context: Context, list: List<String>) {
        context.getSharedPreferences("remote", Context.MODE_PRIVATE).edit().putString("tokens", list.joinToString(",")).apply()
    }

    /** Makes a token for a newly paired phone. The oldest phone is dropped when there are too many. */
    @Synchronized fun addToken(context: Context): String {
        val bytes = ByteArray(24).also { random.nextBytes(it) }
        val token = bytes.joinToString("") { "%02x".format(it) }
        val list = load(context)
        list.add(token)
        while (list.size > MAX_PHONES) list.removeAt(0)
        save(context, list)
        main.post { onChange?.invoke() }
        return token
    }

    @Synchronized fun isToken(context: Context, sent: String): Boolean {
        var match = false
        for (t in load(context)) if (same(sent, t)) match = true // check all, so timing reveals nothing
        return match
    }

    @Synchronized fun phoneCount(context: Context): Int = load(context).size

    @Synchronized fun forgetAll(context: Context) {
        load(context).clear()
        save(context, emptyList())
        code = newCode()
        main.post { onChange?.invoke() }
    }

    /** Compares every character so timing does not reveal how much matched. */
    fun same(a: String, b: String): Boolean {
        var diff = a.length xor b.length
        for (i in 0 until minOf(a.length, b.length)) diff = diff or (a[i].code xor b[i].code)
        return diff == 0
    }
}
