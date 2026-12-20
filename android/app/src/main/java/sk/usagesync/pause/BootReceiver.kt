package sk.usagesync.pause

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** After a restart of the phone, starts watching again if a pause is switched on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) PauseService.sync(context)
    }
}
