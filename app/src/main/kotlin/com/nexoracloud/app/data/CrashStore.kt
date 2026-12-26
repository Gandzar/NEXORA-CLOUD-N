package com.nexoracloud.app.data

import android.content.Context
import java.io.PrintWriter
import java.io.StringWriter

object CrashStore {
    private const val PREFS = "nexora_crash_store"
    private const val KEY_STACK = "last_stack"
    private const val KEY_TIME = "last_time"

    private val initErrors = mutableListOf<String>()

    fun recordInitError(message: String) {
        val entry = "[${System.currentTimeMillis()}] $message"
        initErrors.add(entry)
    }

    fun getInitErrors(): List<String> = initErrors.toList()

    fun saveCrash(ctx: Context, t: Throwable) {
        val sw = StringWriter()
        val pw = PrintWriter(sw)
        t.printStackTrace(pw)
        val stack = sw.toString()
        val initLog = if (initErrors.isNotEmpty()) "\n\n--- Init Warnings / Errors ---\n" + initErrors.joinToString("\n") else ""
        val full = stack + initLog

        try {
            val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            sp.edit()
                .putString(KEY_STACK, full)
                .putLong(KEY_TIME, System.currentTimeMillis())
                .commit()
        } catch (_: Exception) {}
    }

    fun getLatestCrash(ctx: Context): String {
        try {
            val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val stack = sp.getString(KEY_STACK, "").orEmpty()
            val initLog = if (initErrors.isNotEmpty()) "\n\n--- Init Warnings / Errors ---\n" + initErrors.joinToString("\n") else ""
            return if (stack.isNotBlank()) stack + initLog else (if (initErrors.isNotEmpty()) initErrors.joinToString("\n") else "Tidak ada log error yang tersimpan.")
        } catch (e: Exception) {
            return e.stackTraceToString()
        }
    }
}
