package com.utkarsh.kindleturner

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    companion object {
        private const val REQUEST_NOTIFICATIONS = 1

        // Spinner choices: what is saved, and what is shown
        private val KEY_VALUES = listOf(Prefs.ACTION_PREV, Prefs.ACTION_NEXT, Prefs.ACTION_NONE)
        private val KEY_LABELS = listOf("Previous page", "Next page", "Do nothing")

        private val METHOD_VALUES = listOf(Prefs.METHOD_AUTO, Prefs.METHOD_REMOTE, Prefs.METHOD_COMPAT)
        private val METHOD_LABELS = listOf(
            "Auto (recommended)",
            "Remote volume only",
            "Compatibility (silent audio)"
        )
    }

    private lateinit var statusText: TextView
    private lateinit var lastEventText: TextView
    private lateinit var startStopButton: Button
    private lateinit var hostField: EditText
    private lateinit var portField: EditText
    private lateinit var testResultText: TextView
    private lateinit var upSpinner: Spinner
    private lateinit var downSpinner: Spinner
    private lateinit var methodSpinner: Spinner
    private lateinit var methodHintText: TextView
    private lateinit var vibrateErrorBox: CheckBox
    private lateinit var vibrateTurnBox: CheckBox

    private lateinit var sender: PageSender

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById<TextView>(R.id.statusText)
        lastEventText = findViewById<TextView>(R.id.lastEventText)
        startStopButton = findViewById<Button>(R.id.startStopButton)
        hostField = findViewById<EditText>(R.id.hostField)
        portField = findViewById<EditText>(R.id.portField)
        testResultText = findViewById<TextView>(R.id.testResultText)
        upSpinner = findViewById<Spinner>(R.id.upSpinner)
        downSpinner = findViewById<Spinner>(R.id.downSpinner)
        methodSpinner = findViewById<Spinner>(R.id.methodSpinner)
        methodHintText = findViewById<TextView>(R.id.methodHintText)
        vibrateErrorBox = findViewById<CheckBox>(R.id.vibrateErrorBox)
        vibrateTurnBox = findViewById<CheckBox>(R.id.vibrateTurnBox)

        sender = PageSender(this)

        upSpinner.adapter = makeAdapter(KEY_LABELS)
        downSpinner.adapter = makeAdapter(KEY_LABELS)
        methodSpinner.adapter = makeAdapter(METHOD_LABELS)

        loadSettings()

        startStopButton.setOnClickListener {
            if (ReaderStatus.isReading) {
                stopReading()
            } else {
                startReading()
            }
        }

        findViewById<Button>(R.id.testButton).setOnClickListener {
            saveSettings()
            testResultText.text = "Testing..."
            sender.testConnection { ok, message ->
                testResultText.text = if (ok) "Kindle reachable: $message" else "Not reachable: $message"
            }
        }
        findViewById<Button>(R.id.prevButton).setOnClickListener { testTurn(-1) }
        findViewById<Button>(R.id.nextButton).setOnClickListener { testTurn(1) }

        findViewById<Button>(R.id.swapButton).setOnClickListener {
            val up = upSpinner.selectedItemPosition
            upSpinner.setSelection(downSpinner.selectedItemPosition)
            downSpinner.setSelection(up)
            saveSettings()
        }

        findViewById<Button>(R.id.resetAutoButton).setOnClickListener {
            Prefs.setLearnedCompat(this, false)
            updateMethodHint()
            Toast.makeText(this, "Auto will test this phone again next session", Toast.LENGTH_SHORT).show()
        }

        // Opens this app's system page, where battery can be set to "Unrestricted"
        findViewById<Button>(R.id.batteryButton).setOnClickListener {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            intent.data = Uri.parse("package:$packageName")
            startActivity(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        ReaderStatus.setListener { refreshStatus() }
        refreshStatus()
        updateMethodHint()
    }

    override fun onPause() {
        saveSettings()
        ReaderStatus.setListener(null)
        super.onPause()
    }

    override fun onDestroy() {
        sender.shutdown()
        super.onDestroy()
    }

    // ---------- reading session ----------

    private fun startReading() {
        saveSettings()
        if (Prefs.host(this).isEmpty()) {
            Toast.makeText(this, "Enter the Kindle IP address first", Toast.LENGTH_SHORT).show()
            return
        }
        // Android 13+: ask once so the notification (with its Stop button) can show
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            return
        }
        startReadingService()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_NOTIFICATIONS) return
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            Toast.makeText(
                this,
                "No notification allowed: stop reading from this screen instead",
                Toast.LENGTH_LONG
            ).show()
        }
        startReadingService()
    }

    private fun startReadingService() {
        val intent = Intent(this, ReadingService::class.java).setAction(ReadingService.ACTION_START)
        startForegroundService(intent)
    }

    private fun stopReading() {
        // stopService() runs the service's onDestroy(), which gives the keys back
        stopService(Intent(this, ReadingService::class.java))
    }

    private fun testTurn(delta: Int) {
        saveSettings()
        testResultText.text = "Sending..."
        sender.turnPage(delta) { ok, message ->
            val page = if (delta > 0) "Next page" else "Previous page"
            testResultText.text = if (ok) "$page: $message" else "$page failed: $message"
        }
    }

    // ---------- screen ----------

    private fun refreshStatus() {
        if (ReaderStatus.isReading) {
            statusText.text = "Reading is ON\nMethod: ${ReaderStatus.mode}"
            statusText.setTextColor(getColor(R.color.status_on))
            startStopButton.text = "Stop reading"
        } else {
            statusText.text = "Reading is OFF\nVolume keys work normally"
            statusText.setTextColor(getColor(R.color.status_off))
            startStopButton.text = "Start reading"
        }
        lastEventText.text = ReaderStatus.lastEvent
        updateMethodHint()
    }

    private fun updateMethodHint() {
        val picked = if (ReadingService.autoPicksCompat(this)) "Compatibility" else "Remote volume"
        methodHintText.text = "Auto picks on this phone: $picked"
    }

    private fun makeAdapter(labels: List<String>): ArrayAdapter<String> {
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        return adapter
    }

    private fun loadSettings() {
        hostField.setText(Prefs.host(this))
        portField.setText(Prefs.port(this).toString())
        upSpinner.setSelection(indexOrZero(KEY_VALUES, Prefs.upAction(this)))
        downSpinner.setSelection(indexOrZero(KEY_VALUES, Prefs.downAction(this)))
        methodSpinner.setSelection(indexOrZero(METHOD_VALUES, Prefs.method(this)))
        vibrateErrorBox.isChecked = Prefs.vibrateOnError(this)
        vibrateTurnBox.isChecked = Prefs.vibrateOnTurn(this)
    }

    private fun saveSettings() {
        var port = portField.text.toString().trim().toIntOrNull() ?: Prefs.DEFAULT_PORT
        if (port < 1 || port > 65535) port = Prefs.DEFAULT_PORT

        Prefs.save(
            this,
            host = hostField.text.toString().trim(),
            port = port,
            upAction = KEY_VALUES[upSpinner.selectedItemPosition],
            downAction = KEY_VALUES[downSpinner.selectedItemPosition],
            method = METHOD_VALUES[methodSpinner.selectedItemPosition],
            vibrateOnError = vibrateErrorBox.isChecked,
            vibrateOnTurn = vibrateTurnBox.isChecked
        )
    }

    private fun indexOrZero(values: List<String>, value: String): Int {
        val index = values.indexOf(value)
        return if (index >= 0) index else 0
    }
}
