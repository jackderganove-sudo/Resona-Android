/*
 * ArchiveTune (2026)
 * © Rukamori — github.com/rukamori
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */

package moe.rukamori.archivetune.library

import android.content.Context
import com.google.common.collect.ImmutableList
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import moe.rukamori.archivetune.ai.AiMixResponseParser
import moe.rukamori.archivetune.ai.AiServiceConfig
import moe.rukamori.archivetune.ai.ParsedMix
import moe.rukamori.archivetune.ai.ParsedMixTrack
import moe.rukamori.archivetune.ai.AiTextService
import moe.rukamori.archivetune.constants.AiApiKeyKey
import moe.rukamori.archivetune.constants.AiApiValidationStatus
import moe.rukamori.archivetune.constants.AiApiValidationStatusKey
import moe.rukamori.archivetune.constants.AiCustomEndpointKey
import moe.rukamori.archivetune.constants.AiCustomModelKey
import moe.rukamori.archivetune.constants.AiProvider
import moe.rukamori.archivetune.constants.AiProviderKey
import moe.rukamori.archivetune.constants.AiRequestParametersKey
import moe.rukamori.archivetune.constants.AiSelectedModelKey
import moe.rukamori.archivetune.db.entities.Song
import moe.rukamori.archivetune.extensions.toEnum
import moe.rukamori.archivetune.innertube.YouTube
import moe.rukamori.archivetune.innertube.models.SongItem
import moe.rukamori.archivetune.models.MediaMetadata
import moe.rukamori.archivetune.models.toMediaMetadata
import moe.rukamori.archivetune.repository.LibraryTopMixRepository
import moe.rukamori.archivetune.utils.dataStore
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.util.Locale
import javax.inject.Inject

private const val TopMixCountLimit = 5
private const val TopMixCandidateLimit = 100
private const val TopMixSongsPerMix = 50
private const val TopMixPromptCandidateLimit = 80
private const val TopMixRecommendationsPerMix = 15
private const val TopMixMaxTokens = 8192

class RefreshLibraryTopMixesUseCase
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val repository: LibraryTopMixRepository,
    ) {
        suspend operator fun invoke(): RefreshLibraryTopMixesResult {
            val config = readAiConfig()
            if (!config.canCallApi || isAiValidationFailed()) {
                return RefreshLibraryTopMixesResult.Failure(TopMixGenerationFailure.AI_NOT_CONFIGURED)
            }

            val candidates =
                repository
                    .recentSongsForTopMixes(TopMixCandidateLimit)
                    .validateWithYtm()
                    .take(TopMixPromptCandidateLimit)
            if (candidates.isEmpty()) {
                return RefreshLibraryTopMixesResult.Failure(TopMixGenerationFailure.NO_RECENT_HISTORY)
            }

            return runCatching {
                val mixes = requestAiMixes(config = config, candidates = candidates)
                if (mixes.isEmpty()) {
                    RefreshLibraryTopMixesResult.Failure(TopMixGenerationFailure.NO_VALID_MIXES)
                } else {
                    repository.replaceTopMixes(mixes)
                    RefreshLibraryTopMixesResult.Success
                }
            }.getOrElse { throwable ->
                if (throwable is kotlinx.coroutines.CancellationException) throw throwable
                RefreshLibraryTopMixesResult.Failure(
                    reason =
                        if (throwable is TopMixAnswerUnreadable) {
                            TopMixGenerationFailure.ANSWER_UNREADABLE
                        } else {
                            TopMixGenerationFailure.AI_REQUEST_FAILED
                        },
                    cause = throwable,
                )
            }
        }

        private suspend fun readAiConfig(): AiServiceConfig {
            val prefs = context.dataStore.data.first()
            val provider = prefs[AiProviderKey].toEnum(AiProvider.NONE)
            return AiServiceConfig(
                provider = provider,
                apiKey = prefs[AiApiKeyKey].orEmpty(),
                customEndpoint = prefs[AiCustomEndpointKey].orEmpty(),
                requestParameters = prefs[AiRequestParametersKey].orEmpty(),
                model =
                    if (provider == AiProvider.CUSTOM) {
                        prefs[AiCustomModelKey].orEmpty()
                    } else {
                        prefs[AiSelectedModelKey].orEmpty()
                    },
            )
        }

        private suspend fun isAiValidationFailed(): Boolean =
            context.dataStore.data
                .first()[AiApiValidationStatusKey]
                .toEnum(AiApiValidationStatus.UNKNOWN) == AiApiValidationStatus.FAILED

        private suspend fun requestAiMixes(
            config: AiServiceConfig,
            candidates: List<ValidatedTopMixSong>,
        ): List<GeneratedLibraryTopMix> {
            // Resona (round 13): candidates go out as numbers ("n") instead of 11-character ids –
            // shorter answers that fit the token limit and no mistyped ids.
            val candidatePayload =
                JSONArray().apply {
                    candidates.forEachIndexed { index, candidate ->
                        put(
                            JSONObject()
                                .put("n", index + 1)
                                .put("title", candidate.title)
                                .put("artists", candidate.artists.joinToString(", "))
                                .put("album", candidate.albumName.orEmpty()),
                        )
                    }
                }
            val response =
                AiTextService.complete(
                    config = config,
                    systemPrompt =
                        """
                        You are a music curator for Resona.
                        The candidates are the user's recently played songs, numbered by "n" (1 = most recent).
                        Infer genres, styles, eras and moods from artists, titles and albums, and build up to $TopMixCountLimit personal mixes, each with a distinct identity. Some overlap between mixes is fine.
                        For each mix pick fitting candidates by their number and recommend up to $TopMixRecommendationsPerMix more songs by similar artists of the same genre that are not among the candidates. At most $TopMixSongsPerMix songs per mix, no duplicates inside a mix. Quality over quantity.
                        Answer with one compact JSON object and nothing else - no Markdown, no explanation:
                        {"mixes":[{"title":"Late Night Vibes Mix","description":"one short sentence","songs":[3,1,7],"recommendations":[{"title":"Song Title","artist":"Artist Name"}]}]}
                        Every title must contain the word "Mix".
                        """.trimIndent(),
                    userPrompt =
                        JSONObject()
                            .put("maxMixes", TopMixCountLimit)
                            .put("maxSongsPerMix", TopMixSongsPerMix)
                            .put("candidates", candidatePayload)
                            .toString(),
                    temperature = 0.35,
                    maxTokens = TopMixMaxTokens,
                    jsonOutput = true,
                )
            val parsed = AiMixResponseParser.parse(response)
            // Only counts and a hash, never the answer itself.
            Timber.tag("ResonaTopMixes").i(
                "answer: %d chars, hash %08x, %d mixes, %d tracks",
                response.length,
                response.hashCode(),
                parsed.size,
                parsed.sumOf { it.tracks.size },
            )
            if (parsed.isEmpty()) throw TopMixAnswerUnreadable()
            return resolveMixes(parsed, candidates)
        }

        private suspend fun resolveMixes(
            mixes: List<ParsedMix>,
            candidates: List<ValidatedTopMixSong>,
        ): List<GeneratedLibraryTopMix> {
            val candidateById = candidates.associateBy { it.id }
            fun candidateFor(track: ParsedMixTrack): ValidatedTopMixSong? =
                track.candidateNumber?.let { candidates.getOrNull(it - 1) }
                    ?: track.videoId?.let(candidateById::get)
                    ?: track.title?.let { title ->
                        candidates.firstOrNull { candidate ->
                            candidate.title.matchesComparableTitle(title) &&
                                (track.artist == null || candidate.artists.any { it.normalizedForMixMatch().contains(track.artist.normalizedForMixMatch()) || track.artist.normalizedForMixMatch().contains(it.normalizedForMixMatch()) })
                        }
                    }

            // Songs that are not candidates: one YouTube search each, in parallel.
            val searches =
                mixes
                    .flatMap { it.tracks }
                    .filter { candidateFor(it) == null && !it.title.isNullOrBlank() }
                    .map { it.title!!.trim() to it.artist?.trim().orEmpty() }
                    .distinct()
            val resolved =
                kotlinx.coroutines.coroutineScope {
                    searches
                        .map { (title, artist) ->
                            async(kotlinx.coroutines.Dispatchers.IO) {
                                val songs =
                                    YouTube
                                        .search("$artist $title".trim(), YouTube.SearchFilter.FILTER_SONG)
                                        .getOrNull()
                                        ?.items
                                        .orEmpty()
                                        .filterIsInstance<SongItem>()
                                val match =
                                    songs.firstOrNull { song ->
                                        song.title.contains(title, ignoreCase = true) &&
                                            (artist.isEmpty() || song.artists.any { it.name.contains(artist, ignoreCase = true) })
                                    } ?: songs.firstOrNull()
                                match?.let { (title to artist) to ValidatedTopMixSong(it) }
                            }
                        }.awaitAll()
                        .filterNotNull()
                        .toMap()
                }

            val stamp = System.currentTimeMillis()
            return mixes
                .mapIndexedNotNull { index, mix ->
                    val selected =
                        mix.tracks
                            .mapNotNull { track ->
                                candidateFor(track)
                                    ?: track.title?.let { resolved[it.trim() to track.artist?.trim().orEmpty()] }
                            }.distinctBy { it.id }
                            .take(TopMixSongsPerMix)
                    if (selected.isEmpty()) {
                        null
                    } else {
                        GeneratedLibraryTopMix(
                            id = "ai_top_mix_${stamp}_$index",
                            title = mix.title.sanitizeMixTitle(),
                            description = mix.description.sanitizeMixDescription(),
                            tracks = ImmutableList.copyOf(selected.map { it.mediaMetadata }),
                        )
                    }
                }.take(TopMixCountLimit)
        }
    }

/** The model answered, but nothing in it could be read as a mix (shown without the raw answer). */
class TopMixAnswerUnreadable : Exception("AI answer contained no recognizable mixes")

sealed interface RefreshLibraryTopMixesResult {
    data object Success : RefreshLibraryTopMixesResult

    data class Failure(
        val reason: TopMixGenerationFailure,
        val cause: Throwable? = null,
    ) : RefreshLibraryTopMixesResult
}

enum class TopMixGenerationFailure {
    AI_NOT_CONFIGURED,
    NO_RECENT_HISTORY,
    NO_VALID_MIXES,
    AI_REQUEST_FAILED,
    /** Resona (round 13): the answer had no readable mix (shown without the raw text). */
    ANSWER_UNREADABLE,
}

private data class ValidatedTopMixSong(
    val ytmSong: SongItem,
) {
    val id: String
        get() = ytmSong.id
    val title: String
        get() = ytmSong.title
    val artists: List<String>
        get() = ytmSong.artists.map { it.name }
    val albumName: String?
        get() = ytmSong.album?.name
    val mediaMetadata: MediaMetadata
        get() = ytmSong.toMediaMetadata()
}

private suspend fun List<Song>.validateWithYtm(): List<ValidatedTopMixSong> {
    val localSongs = distinctBy { it.id }
    return buildList {
        localSongs.forEach { song ->
            val validatedSong = song.validateWithYtm()
            if (validatedSong != null) {
                add(validatedSong)
            }
        }
    }
}

private suspend fun Song.validateWithYtm(): ValidatedTopMixSong? {
    val query = ytmValidationQuery()
    if (query.isBlank()) return null
    val songs =
        YouTube
            .search(query, YouTube.SearchFilter.FILTER_SONG)
            .getOrNull()
            ?.items
            .orEmpty()
            .filterIsInstance<SongItem>()
    val match =
        songs.firstOrNull { it.id == id }
            ?: songs.firstOrNull { it.matchesLocalIdentity(this) }
    return match?.let { songItem ->
        ValidatedTopMixSong(
            ytmSong = songItem,
        )
    }
}

private fun Song.ytmValidationQuery(): String =
    buildString {
        append(song.title)
        val artistNames = artists.joinToString(" ") { it.name }
        if (artistNames.isNotBlank()) {
            append(' ')
            append(artistNames)
        }
    }.trim()

private fun SongItem.matchesLocalIdentity(song: Song): Boolean =
    title.matchesComparableTitle(song.song.title) && artists.matchesAnyLocalArtist(song)

private fun String.matchesComparableTitle(other: String): Boolean {
    val self = normalizedForMixMatch()
    val target = other.normalizedForMixMatch()
    return self.isNotBlank() &&
        target.isNotBlank() &&
        (self == target || (self.length > 3 && target.contains(self)) || (target.length > 3 && self.contains(target)))
}

private fun List<moe.rukamori.archivetune.innertube.models.Artist>.matchesAnyLocalArtist(song: Song): Boolean {
    val remoteArtists = map { it.name.normalizedForMixMatch() }.filter { it.isNotBlank() }
    val localArtists = song.artists.map { it.name.normalizedForMixMatch() }.filter { it.isNotBlank() }
    if (remoteArtists.isEmpty() || localArtists.isEmpty()) return false
    return localArtists.any { localArtist ->
        remoteArtists.any { remoteArtist ->
            localArtist == remoteArtist ||
                (localArtist.length > 3 && remoteArtist.contains(localArtist)) ||
                (remoteArtist.length > 3 && localArtist.contains(remoteArtist))
        }
    }
}

private fun JSONArray?.toStringList(): List<String> =
    if (this == null) {
        emptyList()
    } else {
        List(length()) { index -> optString(index) }.filter { it.isNotBlank() }
    }

private fun String.sanitizeMixTitle(): String {
    val title =
        lineSequence()
            .firstOrNull()
            .orEmpty()
            .trim()
            .take(80)
            .ifBlank { "Recent Listening Mix" }
    return if (title.contains("mix", ignoreCase = true)) title else "$title Mix"
}

private fun String.sanitizeMixDescription(): String =
    lineSequence()
        .firstOrNull()
        .orEmpty()
        .trim()
        .take(120)
        .ifBlank { "A genre-focused mix based on your recent listening history." }

private fun String.normalizedForMixMatch(): String =
    lowercase(Locale.getDefault())
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .replace(Regex("\\s+"), " ")
