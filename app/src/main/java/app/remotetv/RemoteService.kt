package app.remotetv

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.util.Log

/**
 * Hosts the phone remote server. Runs in the background, started by the app screen, at boot, or by the root boot script.
 */
class RemoteService : Service() {
    companion object {
        private const val TAG = "RemoteTV"
        private const val NOTIFICATION_ID = 1

        /** Address to show on the TV, or null when the service is not running yet. */
        fun address(context: Context): String? {
            val port = context.getSharedPreferences("remote", Context.MODE_PRIVATE).getInt("port", 0)
            val ip = RemoteServer.localIp()
            return if (port > 0 && ip != null) "http://$ip:$port" else null
        }
    }

    private var server: RemoteServer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (server == null) startServer()
        // A foreground service is less likely to be killed on a box with little memory
        val text = address(this) ?: "Remote HP aktif"
        @Suppress("DEPRECATION")
        val notification = Notification.Builder(this)
            .setContentTitle("Remote HP")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_launcher)
            .build()
        startForeground(NOTIFICATION_ID, notification)
        return START_STICKY
    }

    private fun startServer() {
        val prefs = getSharedPreferences("remote", Context.MODE_PRIVATE)
        val s = RemoteServer(this, RemoteInput::pressKey, RemoteInput::typeText)
        if (!s.start()) {
            Log.w(TAG, "Remote server could not start")
            return
        }
        server = s
        prefs.edit().putInt("port", s.port).apply()
        Log.i(TAG, "Phone remote: ${address(this) ?: "no network address"}")
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        getSharedPreferences("remote", Context.MODE_PRIVATE).edit().remove("port").apply()
        super.onDestroy()
    }
}
