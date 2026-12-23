package app.marginalia.ui

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.obsi.core.movie.Movie
import app.obsi.core.movie.MovieMarker
import app.obsi.core.movie.MovieNote
import app.obsi.core.phone.Haptics
import app.obsi.core.ui.GroupCard
import app.obsi.core.ui.ListRow
import app.obsi.core.ui.Poster
import app.obsi.core.ui.PrivateMovies
import app.obsi.core.ui.RowAction

/** A film on Home: its newest watch (the one a tap opens), its name, poster and how many quotes it has. */
private data class HomeFilm(val open: Movie, val label: String, val poster: String, val quotes: Int)

/** The films with quotes, newest watch first, private ones left out. Pure, so Home does it once per change. */
private fun homeFilms(movies: List<Movie>): List<HomeFilm> =
    MovieNote.films(movies)
        .filter { w -> w.none { PrivateMovies.isPrivate(it) } }
        .mapNotNull { w ->
            val n = w.sumOf { m -> m.quotes.count { it.text.isNotBlank() || it.note.isNotBlank() } }
            if (n == 0) return@mapNotNull null
            val last = w.maxBy { it.startedAt }
            HomeFilm(last, last.label, w.firstNotNullOfOrNull { it.film?.poster?.ifBlank { null } }.orEmpty(), n)
        }
        .sortedByDescending { it.open.startedAt }

/** Marks a quote in the film playing now; with none, opens the sheet that starts one. */
fun catchQuote(ctx: Context, nav: Nav) {
    val said = MovieMarker.mark(ctx)
    if (said == null) nav.startMovie() else android.widget.Toast.makeText(ctx, said, android.widget.Toast.LENGTH_SHORT).show()
}

/**
 * Movies near the top of Home, while a film plays or once you have quotes: the film on now with Mark quote, or
 * your latest films as posters. Hold the "Movies" label to catch a quote now. Nothing shows before your first quote.
 */
fun LazyListScope.homeMovies(movies: List<Movie>) {
    val watching = movies.firstOrNull { it.active }
    val films = homeFilms(movies)
    if (watching == null && films.isEmpty()) return
    item("movies-label") { MoviesLabel() }
    if (watching != null) item("movies-now") {
        val nav = LocalNav.current
        val ctx = LocalContext.current
        val view = LocalView.current
        val n = watching.quotes.count { it.text.isNotBlank() }
        Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            GroupCard {
                ListRow(
                    // A private film's name stays out of Home.
                    if (PrivateMovies.isPrivate(watching)) "Watching now" else watching.label,
                    if (n == 0) "Watching now. Tap Mark quote as a line lands." else "Watching now · ${if (n == 1) "1 quote" else "$n quotes"}",
                    Icons.Rounded.Movie,
                    onClick = { nav.openMovie(watching.id) },
                    trailing = { RowAction("Mark quote", { Haptics.start(view); catchQuote(ctx, nav) }) },
                )
            }
        }
    }
    if (films.isNotEmpty()) item("movies-row") { FilmStrip(films.filter { it.open.id != watching?.id }.take(10)) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MoviesLabel() {
    val nav = LocalNav.current
    val ctx = LocalContext.current
    val view = LocalView.current
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "Movies",
            Modifier.weight(1f).combinedClickable(
                onClickLabel = "Open Movies", onLongClickLabel = "Catch a quote now",
                onLongClick = { Haptics.start(view); catchQuote(ctx, nav) }, onClick = nav.openMovies,
            ),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        )
        TextButton(onClick = nav.openMovies) { Text("See all", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Your latest films with quotes, as posters, and a last tile that starts a new one. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FilmStrip(films: List<HomeFilm>) {
    val nav = LocalNav.current
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(films, key = { it.open.id }) { f ->
            Column(
                Modifier.width(88.dp).combinedClickable(onClickLabel = "Open its quotes", onLongClickLabel = "Open Movies", onLongClick = nav.openMovies) { nav.openMovie(f.open.id) },
            ) {
                Poster(f.poster, Modifier.width(88.dp).height(132.dp))
                Text(f.label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (f.quotes == 1) "1 quote" else "${f.quotes} quotes", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item("start") {
            Surface(
                onClick = nav.startMovie, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.width(88.dp).height(132.dp),
            ) {
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(Icons.Rounded.Add, null, Modifier.size(28.dp))
                    Text("Mark quotes", Modifier.padding(top = 6.dp, start = 6.dp, end = 6.dp), style = MaterialTheme.typography.labelMedium, maxLines = 2)
                }
            }
        }
    }
}
