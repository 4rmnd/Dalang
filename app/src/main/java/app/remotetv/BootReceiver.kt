package app.remotetv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts the remote service when the TV boots, so the phone remote is ready without opening anything. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        context.startService(Intent(context, RemoteService::class.java))
    }
}
