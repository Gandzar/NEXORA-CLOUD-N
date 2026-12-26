package com.nexoracloud.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class HealthError(
    val module: String,
    val message: String,
    val timestampMs: Long = System.currentTimeMillis()
)

object AppHealthLogger {
    private const val PREFS = "nexora_app_health"
    private const val KEY_ERRORS = "health_errors_json"

    private val memoryErrors = mutableListOf<HealthError>()

    fun logError(context: Context?, module: String, message: String, t: Throwable? = null) {
        val detail = if (t != null) "$message (${t.javaClass.simpleName}: ${t.message})" else message
        val entry = HealthError(module = module, message = detail)
        synchronized(memoryErrors) {
            memoryErrors.add(entry)
            if (memoryErrors.size > 100) memoryErrors.removeAt(0)
            if (context != null) {
                persist(context)
            }
        }
    }

    fun getErrors(context: Context): List<HealthError> {
        synchronized(memoryErrors) {
            if (memoryErrors.isEmpty()) {
                loadPersisted(context)
            }
            return memoryErrors.toList()
        }
    }

    fun hasErrors(context: Context): Boolean = getErrors(context).isNotEmpty()

    fun clear(context: Context) {
        synchronized(memoryErrors) {
            memoryErrors.clear()
            runCatching {
                val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                sp.edit().remove(KEY_ERRORS).commit()
            }
        }
    }

    private fun persist(context: Context) {
        runCatching {
            val arr = JSONArray()
            memoryErrors.forEach { e ->
                arr.put(JSONObject().put("m", e.module).put("msg", e.message).put("t", e.timestampMs))
            }
            val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            sp.edit().putString(KEY_ERRORS, arr.toString()).commit()
        }
    }

    private fun loadPersisted(context: Context) {
        runCatching {
            val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val raw = sp.getString(KEY_ERRORS, "") ?: ""
            if (raw.isNotBlank()) {
                val arr = JSONArray(raw)
                memoryErrors.clear()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    memoryErrors.add(
                        HealthError(
                            module = obj.optString("m", "General"),
                            message = obj.optString("msg", ""),
                            timestampMs = obj.optLong("t", System.currentTimeMillis())
                        )
                    )
                }
            }
        }
    }
}
