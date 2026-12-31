package com.bumustudios.dualcam.ui.gallery

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.os.Build
import android.util.LruCache
import android.util.Size
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.JoinFull
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.bumustudios.dualcam.R
import com.bumustudios.dualcam.camera.GalleryItem
import com.bumustudios.dualcam.camera.JoinRequest
import com.bumustudios.dualcam.camera.MediaSaver
import com.bumustudios.dualcam.data.Days
import com.bumustudios.dualcam.data.Prefs
import com.bumustudios.dualcam.days.DayWidget
import com.bumustudios.dualcam.days.Reminder
import com.bumustudios.dualcam.reaction.ReactionActivity
import com.bumustudios.dualcam.studio.StudioActivity
import com.bumustudios.dualcam.studio.media.MonthFilm
import com.bumustudios.dualcam.ui.Routes
import com.bumustudios.dualcam.ui.theme.DuoInk
import com.bumustudios.dualcam.ui.theme.DuoLime
import com.bumustudios.dualcam.ui.theme.DuoMuted
import com.bumustudios.dualcam.ui.theme.DuoOutline
import com.bumustudios.dualcam.ui.theme.DuoSurface
import com.bumustudios.dualcam.ui.theme.DuoSurfaceHigh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import com.bumustudios.dualcam.ui.camera.BigButton
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material3.Slider
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

private object ThumbCache : LruCache<String, Bitmap>(120)

/**
 * The gallery: the app's own pictures and videos, as they are in the phone's gallery. "All" lists them by day, newest
 * first. "Days" shows a month as a calendar with one picture a day, makes the film of the month, and holds the daily
 * reminder (off until the person turns it on). "Join 2 photos" takes two pictures from the system's photo picker, so it
 * needs no permission. No bottom bar: back goes to the camera, and so does the Camera button.
 */
@Composable
fun GalleryScreen(onNavigate: (String) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var items by remember { mutableStateOf<List<GalleryItem>?>(null) }
    var open by remember { mutableStateOf<GalleryItem?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var days by rememberSaveable { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(reload) { items = withContext(Dispatchers.IO) { MediaSaver.list(ctx) } }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        var first = true
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) { if (first) first = false else reload++ } }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    // two pictures from the system's photo picker; the camera screen joins them and shows the result
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(2)) { uris ->
        if (uris.size == 2) { JoinRequest.pending = uris[0] to uris[1]; onNavigate(Routes.CAMERA) } else if (uris.isNotEmpty()) message = R.string.msg_join_two
    }

    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onNavigate(Routes.CAMERA) }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), tint = MaterialTheme.colorScheme.onBackground) }
            Text(stringResource(R.string.nav_gallery), style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f).semantics { heading() })
            Row(
                Modifier.heightIn(min = 48.dp).padding(vertical = 6.dp).clip(RoundedCornerShape(50)).background(DuoSurfaceHigh)
                    .clickable(role = Role.Button) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.JoinFull, null, tint = Color.White, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.join_title), color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(DuoSurface).padding(4.dp)) {
            Segment(stringResource(R.string.gallery_all), !days, Modifier.weight(1f)) { days = false }
            Segment(stringResource(R.string.gallery_days), days, Modifier.weight(1f)) { days = true }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val list = items
            when {
                list == null -> {}
                days -> DaysPage(list, onOpen = { open = it }, onCamera = { onNavigate(Routes.CAMERA) }, onFilm = { reload++; open = it })
                list.isEmpty() -> Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.gallery_empty_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(R.string.gallery_empty), style = MaterialTheme.typography.bodyMedium, color = DuoMuted, textAlign = TextAlign.Center)
                }
                else -> AllPage(list) { open = it }
            }
            // the way back to the camera, always in reach of the thumb
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(110.dp).background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background))))
            Row(
                Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 16.dp, bottom = 16.dp).heightIn(min = 56.dp).clip(RoundedCornerShape(28.dp)).background(DuoLime)
                    .clickable(role = Role.Button) { onNavigate(Routes.CAMERA) }.padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.PhotoCamera, null, tint = DuoInk, modifier = Modifier.size(24.dp)); Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.gallery_camera), color = DuoInk, style = MaterialTheme.typography.titleMedium)
            }
        }
    }

    open?.let { item -> Viewer(item, onClose = { open = null }, onDeleted = { open = null; reload++; DayWidget.refresh(ctx) }) }
    message?.let { m -> AlertDialog(onDismissRequest = { message = null }, text = { Text(stringResource(m)) }, confirmButton = { TextButton(onClick = { message = null }) { Text(stringResource(R.string.close)) } }) }
}

@Composable
private fun Segment(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(50)).background(if (selected) DuoLime else Color.Transparent)
            .clickable(onClick = onClick, role = Role.Tab).semantics { this.selected = selected }.padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, color = if (selected) DuoInk else DuoMuted, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center) }
}

/** Everything, newest first, with a line for each day. */
@Composable
private fun AllPage(list: List<GalleryItem>, onOpen: (GalleryItem) -> Unit) {
    val today = Days.dayKey(System.currentTimeMillis())
    val yesterday = Days.dayKey(System.currentTimeMillis() - 86_400_000L)
    val groups = remember(list) { list.groupBy { Days.dayKey(it.dateMillis) }.toList() }
    LazyVerticalGrid(GridCells.Adaptive(104.dp), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 120.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((day, dayItems) in groups) {
            item(key = "d$day", span = { GridItemSpan(maxLineSpan) }) {
                val label = when (day) {
                    today -> stringResource(R.string.gallery_today)
                    yesterday -> stringResource(R.string.gallery_yesterday)
                    else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(dayItems.first().dateMillis))
                }
                Text(label, style = MaterialTheme.typography.labelMedium, color = DuoMuted, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp).semantics { heading() })
            }
            items(dayItems, key = { it.uri.toString() }) { item -> Thumb(item, Modifier.aspectRatio(3f / 4f)) { onOpen(item) } }
        }
    }
}

/**
 * One month as a calendar. A day with a picture shows it; today's cell without one offers the camera; every other day is
 * a plain cell with its number. Nothing is counted against the person.
 */
@Composable
private fun DaysPage(list: List<GalleryItem>, onOpen: (GalleryItem) -> Unit, onCamera: () -> Unit, onFilm: (GalleryItem?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs.get(ctx) }
    val locale = LocalConfiguration.current.locales[0]
    val now = remember { Calendar.getInstance() }
    var year by rememberSaveable { mutableIntStateOf(now.get(Calendar.YEAR)) }
    var month by rememberSaveable { mutableIntStateOf(now.get(Calendar.MONTH) + 1) }
    val today = Days.dayKey(System.currentTimeMillis())
    val byDay = remember(list) { Days.newestPerDay(list.map { it.dateMillis }) }
    val photos = remember(list) { list.filter { !it.isVideo } }
    val photoByDay = remember(photos) { Days.newestPerDay(photos.map { it.dateMillis }) }
    val grid = remember(year, month, byDay) { Days.monthGrid(year, month, Calendar.getInstance(locale).firstDayOfWeek) { byDay[it] } }
    val film = remember(year, month, photoByDay) { Days.filmOrder(photoByDay, year, month) }
    val monthName = remember(year, month, locale) { SimpleDateFormat("LLLL yyyy", locale).format(Calendar.getInstance().apply { clear(); set(year, month - 1, 1) }.time).replaceFirstChar { it.titlecase(locale) } }
    var progress by remember { mutableFloatStateOf(-1f) }
    var failed by remember { mutableStateOf(false) }
    val isThisMonth = year == now.get(Calendar.YEAR) && month == now.get(Calendar.MONTH) + 1

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 120.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (month == 1) { month = 12; year-- } else month-- }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.cd_prev_month), tint = MaterialTheme.colorScheme.onBackground) }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(monthName, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.semantics { heading() })
                Text(stringResource(R.string.days_count, film.size), style = MaterialTheme.typography.bodySmall, color = DuoMuted)
            }
            IconButton(onClick = { if (month == 12) { month = 1; year++ } else month++ }, enabled = !isThisMonth) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.cd_next_month), tint = if (isThisMonth) DuoOutline else MaterialTheme.colorScheme.onBackground)
            }
        }
        Spacer(Modifier.height(6.dp))
        // weekday letters in the phone's own order and language
        val firstDay = Calendar.getInstance(locale).firstDayOfWeek
        // the language's own two-letter names: cutting the short ones made Turkish Monday (Pzt) look like Sunday, and all Arabic days alike
        val names = remember(locale) {
            val f = android.icu.text.SimpleDateFormat("EEEEEE", android.icu.util.ULocale.forLocale(locale))
            List(7) { i -> f.format(Calendar.getInstance().apply { set(Calendar.DAY_OF_WEEK, i + 1) }.time) }
        }
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
            for (i in 0 until 7) Text(names[(firstDay - 1 + i) % 7], Modifier.weight(1f), textAlign = TextAlign.Center, maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelSmall, color = DuoMuted)
        }
        Spacer(Modifier.height(4.dp))
        for (week in grid.chunked(7)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 2.5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (cell in week) {
                    val shape = RoundedCornerShape(12.dp)
                    val key = year * 10000 + month * 100 + cell.day
                    val item = cell.index?.let { list[it] }
                    Box(Modifier.weight(1f).aspectRatio(1f)) {
                        when {
                            cell.day == 0 -> {}
                            item != null -> {
                                val said = stringResource(R.string.days_day_cd, DateFormat.getDateInstance(DateFormat.LONG).format(Date(item.dateMillis)))
                                Box(Modifier.fillMaxSize().clip(shape).clickable(role = Role.Button) { onOpen(item) }.semantics { contentDescription = said }) {
                                    Thumb(item, Modifier.fillMaxSize(), badge = false, onClick = null)
                                    Box(Modifier.fillMaxWidth().height(22.dp).background(Brush.verticalGradient(listOf(Color(0x99000000), Color.Transparent))))
                                    Text("${cell.day}", color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 5.dp, top = 2.dp).clearAndSetSemantics { })
                                }
                            }
                            key == today -> {
                                val said = stringResource(R.string.days_today_cd)
                                Box(Modifier.fillMaxSize().clip(shape).border(1.5.dp, DuoLime, shape).clickable(onClick = onCamera, role = Role.Button).semantics { contentDescription = said }, contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Add, null, tint = DuoLime, modifier = Modifier.size(20.dp))
                                }
                            }
                            else -> Box(Modifier.fillMaxSize().clip(shape).background(DuoSurface).clearAndSetSemantics { }) {
                                Text("${cell.day}", color = if (key > today) DuoOutline else DuoMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 5.dp, top = 2.dp))
                            }
                        }
                    }
                }
                repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        Spacer(Modifier.height(12.dp))

        // the film of the month: from three pictures up; below that, how many are needed, in plain words
        val canFilm = film.size >= Days.FILM_MIN && progress < 0f
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(DuoSurface).clickable(enabled = canFilm, role = Role.Button) {
                progress = 0f
                scope.launch {
                    val made = withContext(Dispatchers.Default) { runCatching { MonthFilm(ctx, film.map { photos[it].uri }).run { p -> progress = p } }.getOrNull() }
                    progress = -1f
                    if (made == null) failed = true
                    else { DayWidget.refresh(ctx); onFilm(withContext(Dispatchers.IO) { MediaSaver.list(ctx).firstOrNull { it.uri == made } }) }
                }
            }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(if (film.size >= Days.FILM_MIN) DuoLime else DuoSurfaceHigh), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.PlayArrow, null, tint = if (film.size >= Days.FILM_MIN) DuoInk else DuoMuted, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(if (progress >= 0f) R.string.film_making else R.string.film_make, monthName), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                if (progress >= 0f) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp), color = DuoLime, trackColor = DuoSurfaceHigh)
                else Text(
                    if (film.size >= Days.FILM_MIN) stringResource(R.string.film_sub, film.size, Days.filmSeconds(film.size)) else stringResource(R.string.film_need, film.size),
                    style = MaterialTheme.typography.bodySmall, color = DuoMuted,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        ReminderRow(prefs)
    }
    if (failed) AlertDialog(onDismissRequest = { failed = false }, text = { Text(stringResource(R.string.film_failed)) }, confirmButton = { TextButton(onClick = { failed = false }) { Text(stringResource(R.string.close)) } })
}

/**
 * The daily reminder. Off until the person turns it on here; only then is Android asked for the notification permission
 * (Android 13 and newer) and an alarm set. One local notice a day at most, and none on a day that already has a picture.
 */
@Composable
fun ReminderRow(prefs: Prefs) {
    val ctx = LocalContext.current
    val on by prefs.reminderOn.collectAsState()
    val minutes by prefs.reminderMinutes.collectAsState()
    var denied by remember { mutableStateOf(false) }
    fun turnOn() { prefs.setReminderOn(true); Reminder.apply(ctx) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) turnOn() else denied = true }
    val time = remember(minutes) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, minutes / 60); set(Calendar.MINUTE, minutes % 60) }.time) }
    val change: (Boolean) -> Unit = { want ->
        denied = false
        if (!want) { prefs.setReminderOn(false); Reminder.apply(ctx) }
        else if (Reminder.mayNotify(ctx)) turnOn()
        else if (Build.VERSION.SDK_INT >= 33) ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(DuoSurface)) {
        Row(Modifier.fillMaxWidth().clickable(role = Role.Switch) { change(!on) }.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.NotificationsNone, null, tint = if (on) DuoLime else DuoMuted, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.reminder_title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(if (on) stringResource(R.string.reminder_on_at, time) else stringResource(R.string.reminder_off), style = MaterialTheme.typography.bodySmall, color = DuoMuted)
            }
            Switch(checked = on, onCheckedChange = null)
        }
        if (on) {
            TextButton(onClick = {
                android.app.TimePickerDialog(ctx, { _, h, m -> prefs.setReminderMinutes(h * 60 + m); Reminder.apply(ctx) }, minutes / 60, minutes % 60, android.text.format.DateFormat.is24HourFormat(ctx)).show()
            }, modifier = Modifier.padding(start = 42.dp, bottom = 4.dp)) { Text(stringResource(R.string.reminder_time)) }
        }
        if (denied) Text(stringResource(R.string.reminder_denied), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 50.dp, end = 14.dp, bottom = 12.dp))
    }
}

@Composable
private fun Thumb(item: GalleryItem, modifier: Modifier, badge: Boolean = true, onClick: (() -> Unit)?) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(ThumbCache.get(item.uri.toString()), item.uri) {
        if (value == null) value = withContext(Dispatchers.IO) { loadThumb(ctx, item) }?.also { ThumbCache.put(item.uri.toString(), it) }
    }
    // for a screen reader: what it is and when it was made, not the file's name
    val said = stringResource(if (item.isVideo) R.string.mode_video else R.string.mode_photo) + ", " +
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.dateMillis))
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(DuoSurfaceHigh).then(if (onClick != null) Modifier.clickable(onClick = onClick, role = Role.Button) else Modifier)) {
        bmp?.let { Image(it.asImageBitmap(), if (onClick != null) said else null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        if (item.isVideo && badge) {
            Row(Modifier.align(Alignment.BottomStart).padding(5.dp).clip(RoundedCornerShape(50)).background(Color(0xB80B0D10)).padding(start = 4.dp, end = 7.dp, top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(14.dp))
                val s = item.durationMs / 1000
                Text("%d:%02d".format(s / 60, s % 60), color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun loadThumb(ctx: android.content.Context, item: GalleryItem): Bitmap? = runCatching {
    if (Build.VERSION.SDK_INT >= 29) ctx.contentResolver.loadThumbnail(item.uri, Size(320, 320), null)
    else {
        val path = ctx.contentResolver.query(item.uri, arrayOf(android.provider.MediaStore.MediaColumns.DATA), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: return@runCatching null
        if (item.isVideo) ThumbnailUtils.createVideoThumbnail(path, android.provider.MediaStore.Video.Thumbnails.MINI_KIND)
        else BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 8 })
    }
}.getOrNull()

@Composable
private fun Viewer(item: GalleryItem, onClose: () -> Unit, onDeleted: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var confirm by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // built like the result screen: the picture in the room that is left, every control with its word below it
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back), tint = Color.White) }
                Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.dateMillis)), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f).semantics { heading() })
            }
            if (item.isVideo) VideoPane(item, Modifier.weight(1f).fillMaxWidth())
            else {
                val bmp by produceState<Bitmap?>(null, item.uri) {
                    value = withContext(Dispatchers.IO) {
                        runCatching {
                            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            ctx.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, o) }
                            var sample = 1
                            while (o.outWidth / sample > 2048 || o.outHeight / sample > 2048) sample *= 2
                            ctx.contentResolver.openInputStream(item.uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
                        }.getOrNull()
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                    bmp?.let {
                        val ratio = it.width.toFloat() / it.height
                        Image(it.asImageBitmap(), stringResource(R.string.res_picture), contentScale = ContentScale.Fit, modifier = Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 1f).clip(RoundedCornerShape(22.dp)))
                    }
                }
            }
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 6.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (item.isVideo) Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigButton(Icons.Rounded.ContentCut, stringResource(R.string.studio_title), lime = false, modifier = Modifier.weight(1f).fillMaxHeight(), said = stringResource(R.string.studio_open)) { ctx.startActivity(StudioActivity.intent(ctx, item.uri, item.name)) }
                    BigButton(Icons.Rounded.EmojiEmotions, stringResource(R.string.mode_react), lime = false, modifier = Modifier.weight(1f).fillMaxHeight(), said = stringResource(R.string.reaction_open_with)) { ctx.startActivity(ReactionActivity.intent(ctx, item.uri)) }
                }
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    BigButton(Icons.Rounded.IosShare, stringResource(R.string.res_share), lime = true, modifier = Modifier.weight(1.7f).fillMaxHeight()) {
                        val send = Intent(Intent.ACTION_SEND).setType(if (item.isVideo) "video/mp4" else "image/jpeg")
                            .putExtra(Intent.EXTRA_STREAM, item.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        runCatching { ctx.startActivity(Intent.createChooser(send, null)) }
                    }
                    BigButton(Icons.Rounded.DeleteOutline, stringResource(R.string.cd_delete), lime = false, modifier = Modifier.weight(1f).fillMaxHeight()) { confirm = true }
                }
            }
        }
        BackHandler { onClose() }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.delete_title)) },
            text = { Text(stringResource(R.string.delete_body)) },
            confirmButton = { TextButton(onClick = { confirm = false; scope.launch { if (withContext(Dispatchers.IO) { MediaSaver.delete(ctx, item) }) onDeleted() else failed = true } }) { Text(stringResource(R.string.cd_delete)) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (failed) {
        AlertDialog(onDismissRequest = { failed = false }, title = { Text(stringResource(R.string.delete_failed)) }, confirmButton = { TextButton(onClick = { failed = false }) { Text(stringResource(R.string.close)) } })
    }
}

/** A video in the viewer: it plays at once; one button for play and pause, a bar to move in it, and the time in words. */
@Composable
private fun VideoPane(item: GalleryItem, modifier: Modifier) {
    var view by remember { mutableStateOf<VideoView?>(null) }
    var playing by remember { mutableStateOf(false) }
    var length by remember { mutableIntStateOf(item.durationMs.toInt()) }
    var at by remember { mutableIntStateOf(0) }
    LaunchedEffect(view) {
        while (true) { view?.let { v -> playing = v.isPlaying; if (v.duration > 0) length = v.duration; at = v.currentPosition.coerceAtMost(length) }; delay(200) }
    }
    val time = "\u2066%s / %s\u2069".format(clock(at), clock(length))   // kept left to right in Arabic too
    val toggle: () -> Unit = { view?.let { v -> if (v.isPlaying) v.pause() else { if (length > 0 && at >= length - 250) v.seekTo(0); v.start() }; playing = v.isPlaying } }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
            AndroidView(
                modifier = Modifier.clearAndSetSemantics { },
                factory = { c -> VideoView(c).apply { setVideoURI(item.uri); setOnPreparedListener { start() }; setOnErrorListener { _, _, _ -> true }; view = this } },
                onRelease = { it.stopPlayback() },
            )
        }
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = toggle) { Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, stringResource(if (playing) R.string.studio_pause else R.string.studio_play), tint = Color.White) }
            Slider(
                value = at.toFloat(), onValueChange = { at = it.toInt(); view?.seekTo(at) }, valueRange = 0f..length.coerceAtLeast(1).toFloat(),
                modifier = Modifier.weight(1f).semantics { stateDescription = time },
            )
            Text(time, color = DuoMuted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 10.dp).clearAndSetSemantics { })
        }
    }
}

private fun clock(ms: Int): String { val s = (ms + 500) / 1000; return "%d:%02d".format(s / 60, s % 60) }
