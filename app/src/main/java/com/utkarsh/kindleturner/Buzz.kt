package com.utkarsh.kindleturner

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

// Short vibrations, useful when the phone screen is off under a blanket.
object Buzz {

    private fun vibrator(context: Context): Vibrator {
        return if (Build.VERSION.SDK_INT >= 31) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
            manager.defaultVibrator
        } else {
            oldVibrator(context)
        }
    }

    @Suppress("DEPRECATION")
    private fun oldVibrator(context: Context): Vibrator {
        return context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }

    // One tiny tick: a page was sent
    fun tick(context: Context) {
        vibrator(context).vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    // Two buzzes: the Kindle didn't get it
    fun error(context: Context) {
        val pattern = longArrayOf(0, 120, 100, 120) // wait, buzz, pause, buzz
        vibrator(context).vibrate(VibrationEffect.createWaveform(pattern, -1))
    }
}
