package com.familyconnect.app.model

enum class AppToastDuration(val milliseconds: Long) {
    Short(4_000), Long(8_000), Indefinite(kotlin.Long.MAX_VALUE),
}
