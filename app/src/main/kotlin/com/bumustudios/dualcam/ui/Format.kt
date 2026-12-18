package com.bumustudios.dualcam.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow

fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

@Composable
fun fileSize(bytes: Long): String = Formatter.formatShortFileSize(LocalContext.current, bytes)

@Composable
fun relativeTime(thenMillis: Long, now: Long = System.currentTimeMillis()): String =
    if (now - thenMillis < DateUtils.MINUTE_IN_MILLIS) androidx.compose.ui.res.stringResource(com.bumustudios.dualcam.R.string.time_now)
    else DateUtils.getRelativeTimeSpanString(thenMillis, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString()

/** The file name with its tail (extension and last characters) always visible. */
@Composable
fun FileNameText(
    name: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    tailChars: Int = 11,
) {
    if (name.length <= tailChars + 4) {
        Text(text = name, style = style, color = color, maxLines = 1, modifier = modifier)
        return
    }
    // a file name reads left to right in every UI language: keep head and tail in that order inside an RTL layout
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides androidx.compose.ui.unit.LayoutDirection.Ltr) {
        Row(modifier = modifier) {
            Text(name.dropLast(tailChars), style = style, color = color, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            Text(name.takeLast(tailChars), style = style, color = color, maxLines = 1, softWrap = false)
        }
    }
}

fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Suppress("unused") private val keep = Modifier.fillMaxWidth()
