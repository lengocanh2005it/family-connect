package com.familyconnect.app.testing

import kotlin.random.Random

internal fun Random.nextTestText(length: Int): String {
    val characters = "Lorem ipsum 0123456789 áệ漢字!?\n\t"
    return buildString(length) {
        repeat(length) { append(characters[this@nextTestText.nextInt(characters.length)]) }
    }
}
