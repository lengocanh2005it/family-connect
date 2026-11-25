package com.familyconnect.app.model

class AppToastAction(val label: String, val onClick: () -> Unit) {
    init { require(label.isNotBlank()) { "Toast action label must not be blank" } }
}
