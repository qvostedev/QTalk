package com.qvoste.qtalk.support

object AppLog {
    var sink: (level: String, message: String) -> Unit = { _, _ -> }

    fun info(message: String) = sink("INFO", message)

    fun warn(message: String) = sink("WARNING", message)
}
