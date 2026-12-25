package com.weenas.miconnect

internal object MiPlayLog {
    fun d(tag: String, msg: String) {
        runCatching { android.util.Log.d(tag, msg) }
    }

    fun i(tag: String, msg: String) {
        runCatching { android.util.Log.i(tag, msg) }
    }

    fun w(tag: String, msg: String) {
        runCatching { android.util.Log.w(tag, msg) }
    }

    fun w(tag: String, msg: String, tr: Throwable?) {
        runCatching { android.util.Log.w(tag, msg, tr) }
    }

    fun e(tag: String, msg: String, tr: Throwable? = null) {
        runCatching { android.util.Log.e(tag, msg, tr) }
    }

    fun personal(value: String): String = value
}
