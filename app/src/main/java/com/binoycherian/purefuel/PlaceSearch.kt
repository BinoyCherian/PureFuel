package com.binoycherian.purefuel

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private const val SUGGEST_DELAY_MS = 350L

/** The whole screen for filling in one end of a trip, so that the keyboard hides nothing. */
@Composable
internal fun PlaceSearch(trip: TripModel, end: TripEnd, here: Fix?, onLocate: () -> Unit) {
    val state = trip.state
    val places = trip.places
    val text = if (end == TripEnd.FROM) state.from else state.to
    val focus = remember { FocusRequester() }
    // All selected, so that typing replaces what is there.
    var field by remember(end, state.saving) { mutableStateOf(TextFieldValue(text, TextRange(0, text.length))) }

    BackHandler { trip.closeSearch() }
    LaunchedEffect(end, state.saving) { focus.requestFocus() }
    // Waits for a pause in typing; a new letter cancels the wait.
    LaunchedEffect(text) {
        delay(SUGGEST_DELAY_MS)
        trip.suggest(end)
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { trip.closeSearch() }, modifier = Modifier.offset(x = (-12).dp)) {
            Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.back))
        }
        val remove = stringResource(R.string.remove)
        OutlinedTextField(
            value = field,
            onValueChange = {
                val changed = it.text != field.text
                field = it
                if (changed) trip.type(end, it.text)
            },
            label = {
                Text(stringResource(when {
                    state.saving == Shortcut.HOME -> R.string.place_set_home
                    state.saving == Shortcut.WORK -> R.string.place_set_work
                    end == TripEnd.FROM -> R.string.trip_from
                    else -> R.string.trip_to
                }))
            },
            singleLine = true,
            modifier = Modifier.weight(1f).focusRequester(focus),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { trip.find(end) }),
            trailingIcon = {
                if (field.text.isNotEmpty()) TextButton(
                    onClick = { field = TextFieldValue(); trip.type(end, "") },
                    modifier = Modifier.semantics { contentDescription = remove }
                ) { Text("✕", color = Muted) }
            }
        )
    }
    Problems(state)

    if (state.saving == null) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ShortcutTile(trip, Shortcut.HOME, places.home, stringResource(R.string.place_home), Modifier.weight(1f))
            ShortcutTile(trip, Shortcut.WORK, places.work, stringResource(R.string.place_work), Modifier.weight(1f))
        }
        if (end == TripEnd.FROM) PlaceRow(stringResource(R.string.trip_use_location), "") {
            trip.useMyLocation()
            if (here == null) onLocate()
        }
    }

    if (state.choices.isNotEmpty()) state.choices.forEach { Place(it) { trip.choose(it) } }
    else if (text.trim().length < 3 && places.recent.isNotEmpty()) {
        Text(stringResource(R.string.place_recent), color = Muted, fontSize = 12.sp)
        places.recent.forEach { Place(it) { trip.choose(it) } }
        TextButton(onClick = { trip.clearRecent() }) { Text(stringResource(R.string.place_clear_recent), color = Muted) }
    }
    Text(stringResource(R.string.trip_privacy), color = Muted, fontSize = 10.sp)
}

/** An unset one asks for the address; a set one is used directly, and ✎ changes it. */
@Composable
private fun ShortcutTile(trip: TripModel, shortcut: Shortcut, saved: GeoPlace?, label: String, modifier: Modifier) {
    val edit = stringResource(R.string.edit)
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(Panel)
            .clickable { if (saved == null) trip.setShortcut(shortcut) else trip.choose(saved) }
            .padding(start = 12.dp).heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(if (saved == null) "+ $label" else label, color = Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            if (saved != null) Text(saved.label.substringBefore(" ("), color = Muted, fontSize = 11.sp, maxLines = 1)
        }
        if (saved != null) TextButton(
            onClick = { trip.setShortcut(shortcut) }, modifier = Modifier.semantics { contentDescription = edit }
        ) { Text("✎", color = Muted) }
    }
}

/** The address on one line, and where it is below. */
@Composable
private fun Place(place: GeoPlace, onClick: () -> Unit) {
    val name = place.label.substringBefore(" (")
    PlaceRow(name, place.label.removePrefix(name).trim().removeSurrounding("(", ")"), onClick)
}

@Composable
private fun PlaceRow(title: String, detail: String, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Panel).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(title, fontSize = 14.sp)
        if (detail.isNotBlank()) Text(detail, color = Muted, fontSize = 11.sp)
    }
}
