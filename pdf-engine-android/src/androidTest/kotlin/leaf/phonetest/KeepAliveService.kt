package leaf.phonetest

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Test app only. Shows "Leaf engine tests running" while the tests run. A process with a notification like this is never frozen; without
 * it the phone's own background freezer (seen on the OPPO test phone: every thread "in the refrigerator") stops the test app mid-test,
 * and a test looks stuck when Leaf is not. (A blank screen did not work: the test runner closes every screen after each test.)
 */
class KeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Leaf tests", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, CHANNEL).setContentTitle("Leaf engine tests running").setSmallIcon(android.R.drawable.ic_menu_info_details).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
        return START_NOT_STICKY
    }

    companion object { const val CHANNEL = "leaf-tests" }
}
