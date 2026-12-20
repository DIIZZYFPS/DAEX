package com.daex.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.daex.android.framework.cards.ActionCard
import com.daex.android.framework.cards.Forecast
import com.daex.android.framework.cards.Lengths
import com.daex.android.framework.cards.Place
import com.daex.android.framework.cards.Route
import com.daex.android.ui.theme.DaexTheme

/** A card that answers: the weather, the way to a place, what is close. Nothing has to be opened. */
@Suppress("FunctionNaming")
@Composable
fun InfoCardView(
    card: ActionCard,
    isFresh: Boolean,
    onOpen: (ActionCard) -> Unit,
    onChoose: (ActionCard) -> Unit
) {
    val tones = DaexTheme.colors.tones
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(DaexTheme.colors.surface)
            .border(HAIRLINE_DP.dp, hairline(), RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CardHead(card, isFresh, hasFigure = card.route == null)
        card.forecast?.let { ForecastFacts(it) }
        card.route?.let { RouteFacts(card, it, isFresh, onChoose) }
        card.places?.let { PlaceRows(it) { i -> onOpen(card.copy(choice = i)) } }
        if (card.forecast == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SmallPrint("© OpenStreetMap", Modifier.weight(1f))
                WordButton("open in maps") { onOpen(card) }
            }
        }
    }
}

@Suppress("FunctionNaming")
@Composable
private fun SmallPrint(text: String, modifier: Modifier = Modifier) =
    BasicText(text, modifier, DaexTheme.typography.mono.copy(color = DaexTheme.colors.tones.hint, fontSize = 11.sp))

@Suppress("FunctionNaming")
@Composable
private fun BigFact(text: String, about: String) {
    val tones = DaexTheme.colors.tones
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicText(
            text,
            style = DaexTheme.typography.body1.copy(color = tones.white, fontSize = 30.sp, lineHeight = 34.sp)
        )
        BasicText(
            about,
            modifier = Modifier.padding(bottom = 4.dp),
            style = DaexTheme.typography.body2.copy(color = tones.soft)
        )
    }
}

@Suppress("FunctionNaming")
@Composable
private fun RouteFacts(card: ActionCard, route: Route, isFresh: Boolean, onChoose: (ActionCard) -> Unit) {
    val mode = card.picked?.value
    val trip = route.trips[mode]
    val start = if (route.from.isRough) "near you" else route.from.name
    val isSearching = trip == null && mode != "transit" && mode !in route.without
    if (trip != null) {
        BigFact(Lengths.time(trip.seconds), "arrive ${trip.arrival}")
    } else {
        CardNote(
            when {
                isSearching -> "Looking up the route…"
                mode == "transit" -> "Transit times are in your maps app."
                else -> "No route found this way."
            }
        )
    }
    RoutePlot(route, mode, isSearching, isFresh)
    val meters = trip?.meters?.let { Lengths.distance(it) }
    Ends(meters ?: "${Lengths.distance(route.from.distanceTo(route.to))} straight", start, route.to.name)
    Choices(
        options = card.choices.mapIndexed { i, way -> i to way.label },
        picked = card.choice,
        onPick = { onChoose(card.copy(choice = it)) },
        modifier = Modifier.fillMaxWidth(),
        fill = true
    )
    SmallPrint(if (route.from.isRough) "without traffic · from your rough location" else "without traffic")
}

/** Where it starts, how far it is, and where it ends: under the plot, in that order. */
@Suppress("FunctionNaming")
@Composable
private fun Ends(distance: String, from: String, to: String) {
    val tones = DaexTheme.colors.tones
    val end = DaexTheme.typography.mono.copy(color = tones.soft, fontSize = 12.sp)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(from, Modifier.weight(1f), end, maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicText(distance, style = DaexTheme.typography.mono.copy(color = tones.white, fontSize = 14.sp))
        BasicText(
            to,
            Modifier.weight(1f),
            end.copy(textAlign = TextAlign.End),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Suppress("FunctionNaming")
@Composable
private fun ForecastFacts(forecast: Forecast) {
    val tones = DaexTheme.colors.tones
    val asked = forecast.days[forecast.asked]
    if (forecast.asked == 0 && forecast.now != null) {
        BigFact("${forecast.now}°", "${forecast.nowSky} now · ${asked.low}° to ${asked.high}° · ${asked.rain}% rain")
    } else {
        BigFact("${asked.high}°", "${asked.sky} · low ${asked.low}° · ${asked.rain}% rain")
    }
    Column {
        forecast.days.take(maxOf(DAYS_SHOWN, forecast.asked + 1)).forEachIndexed { i, day ->
            val ink = if (i == forecast.asked) tones.white else tones.dim
            val mono = DaexTheme.typography.mono.copy(color = ink, fontSize = 13.sp)
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                BasicText(if (i == 0) "today" else day.name.take(DAY_LETTERS).lowercase(), Modifier.width(56.dp), mono)
                BasicText(day.sky, Modifier.weight(1f), mono, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText("${day.rain}%", Modifier.width(44.dp), mono.copy(textAlign = TextAlign.End))
                BasicText("${day.low}° ${day.high}°", Modifier.width(84.dp), mono.copy(textAlign = TextAlign.End))
            }
        }
    }
}

@Suppress("FunctionNaming")
@Composable
private fun PlaceRows(places: List<Place>, onOpen: (Int) -> Unit) {
    val tones = DaexTheme.colors.tones
    val name = DaexTheme.typography.body1.copy(color = tones.white, fontSize = 15.sp)
    val address = DaexTheme.typography.body2.copy(color = tones.dim, fontSize = 13.sp)
    Column {
        places.forEachIndexed { i, place ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button) { onOpen(i) }
                    .heightIn(min = 48.dp)
                    .padding(vertical = 6.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    BasicText(place.spot.name, style = name)
                    if (place.address.isNotEmpty()) {
                        BasicText(place.address, style = address)
                    }
                }
                Spacer(Modifier.width(12.dp))
                BasicText(
                    Lengths.distance(place.meters),
                    style = DaexTheme.typography.mono.copy(color = tones.soft, fontSize = 13.sp)
                )
            }
        }
    }
}

private const val DAYS_SHOWN = 4
private const val DAY_LETTERS = 3
