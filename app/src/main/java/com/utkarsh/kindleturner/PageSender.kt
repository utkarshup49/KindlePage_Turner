package com.utkarsh.kindleturner

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

// Sends page-turn requests to KOReader's HTTP server.
//
// KOReader endpoints (from plugins/httpinspector.koplugin):
//   next page:     GET http://<kindle-ip>:8080/koreader/event/GotoViewRel/1
//   previous page: GET http://<kindle-ip>:8080/koreader/event/GotoViewRel/-1
//
// Requests run one at a time on a background thread, so a key press never
// waits for the network. The result comes back on the main thread.
class PageSender(context: Context) {

    companion object {
        private const val CONNECT_TIMEOUT_MS = 1500
        private const val READ_TIMEOUT_MS = 2500
        // If the Kindle is slow or asleep, don't queue up a pile of old presses
        private const val MAX_WAITING = 3
    }

    private val appContext = context.applicationContext
    private val worker = Executors.newSingleThreadExecutor()
    private val mainThread = Handler(Looper.getMainLooper())
    private val waiting = AtomicInteger(0)
    private val wakeLock: PowerManager.WakeLock

    init {
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "KindleTurner:send")
        wakeLock.setReferenceCounted(false)
    }

    // delta = 1 for the next page, -1 for the previous page
    fun turnPage(delta: Int, onDone: (ok: Boolean, message: String) -> Unit) {
        send("/koreader/event/GotoViewRel/$delta", onDone)
    }

    // Asks for KOReader's help page: proves the server answers, turns no page
    fun testConnection(onDone: (ok: Boolean, message: String) -> Unit) {
        send("/koreader/", onDone)
    }

    fun shutdown() {
        worker.shutdownNow()
        if (wakeLock.isHeld) wakeLock.release()
    }

    private fun send(path: String, onDone: (ok: Boolean, message: String) -> Unit) {
        val host = Prefs.host(appContext)
        if (host.isEmpty()) {
            onDone(false, "Set the Kindle IP address first")
            return
        }
        if (waiting.get() >= MAX_WAITING) {
            onDone(false, "Skipped: still waiting for the Kindle")
            return
        }
        val url = "http://$host:${Prefs.port(appContext)}$path"

        waiting.incrementAndGet()
        // Keep the CPU awake until the request finishes (10 s safety limit)
        wakeLock.acquire(10_000)

        worker.execute {
            val startTime = SystemClock.elapsedRealtime()
            var ok = false
            var message = ""
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = CONNECT_TIMEOUT_MS
                connection.readTimeout = READ_TIMEOUT_MS
                connection.useCaches = false
                try {
                    val code = connection.responseCode
                    val time = SystemClock.elapsedRealtime() - startTime
                    ok = code in 200..299
                    message = if (ok) "OK ($time ms)" else "Kindle answered HTTP $code"
                } finally {
                    connection.disconnect()
                }
            } catch (e: SocketTimeoutException) {
                message = "No answer - Kindle asleep or its Wi-Fi off?"
            } catch (e: ConnectException) {
                message = "Can't connect - is KOReader open with the HTTP server started?"
            } catch (e: NoRouteToHostException) {
                message = "Kindle not found on this Wi-Fi - check the IP"
            } catch (e: UnknownHostException) {
                message = "Unknown address: $host"
            } catch (e: Exception) {
                message = "Error: ${e.message ?: e.javaClass.simpleName}"
            } finally {
                if (waiting.decrementAndGet() == 0 && wakeLock.isHeld) {
                    wakeLock.release()
                }
            }

            val finalOk = ok
            val finalMessage = message
            mainThread.post { onDone(finalOk, finalMessage) }
        }
    }
}
