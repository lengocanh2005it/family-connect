package com.familyconnect.app.ui.common.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.familyconnect.app.ui.common.theme.AppShapes
import java.text.Normalizer

@Composable
fun AppAvatar(text: String, modifier: Modifier = Modifier.size(44.dp)) {
    Box(
        modifier.clip(AppShapes.small).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            avatarInitials(text),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            style = MaterialTheme.typography.titleSmall,
        )
    }
}


/**
 * Up to two initials: the first letters of the first and the last word made only of letters and
 * digits. Vietnamese names put the given name last, so "Lê Văn Bảo" gives "LB"; punctuated words
 * are skipped, so "Owner A (demo)" gives "OA". Falls back to the first letter or digit, then "?".
 */
internal fun avatarInitials(name: String): String {
    // NFC, so a Vietnamese letter typed with a combining accent counts as one letter.
    val text = Normalizer.normalize(name, Normalizer.Form.NFC)
    val words = text.split(Regex("\\s+")).filter { word -> word.isNotEmpty() && word.all(Char::isLetterOrDigit) }
    val picked = if (words.size > 1) listOf(words.first(), words.last()) else words
    val initials = picked.joinToString("") { it.first().uppercase() }
    return initials.ifEmpty { text.firstOrNull(Char::isLetterOrDigit)?.uppercase() ?: "?" }
}
