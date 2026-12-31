package com.aumakua.app.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink

/** Only explicit @mentions are internal profiles; email addresses are not mentions. */
internal fun biographyMentions(text: String): List<Pair<IntRange, String>> =
    Regex("(?<![A-Za-z0-9_.@])@([A-Za-z0-9_](?:[A-Za-z0-9_.]{0,28}[A-Za-z0-9_])?)(?![A-Za-z0-9_])")
        .findAll(text).map { it.range to it.groupValues[1] }.toList()

@Composable
fun ProfileBiography(text: String, onProfile: (String) -> Unit) {
    val color = MaterialTheme.colorScheme.primary
    Text(buildAnnotatedString {
        var end = 0
        for ((range, username) in biographyMentions(text)) {
            append(text.substring(end, range.first))
            withLink(LinkAnnotation.Clickable(username, TextLinkStyles(style = SpanStyle(color = color))) {
                onProfile(username)
            }) { append(text.substring(range)) }
            end = range.last + 1
        }
        append(text.substring(end))
    }, style = MaterialTheme.typography.bodyMedium)
}
