package com.utkarsh.kindleturner

// Shared state between the service and the screen.
// Only touched on the main thread.
object ReaderStatus {

    var isReading = false
    var mode = ""                    // which capture method is in use
    var lastEvent = "No key presses yet"

    private var listener: (() -> Unit)? = null

    fun setListener(newListener: (() -> Unit)?) {
        listener = newListener
    }

    fun changed() {
        listener?.invoke()
    }
}
