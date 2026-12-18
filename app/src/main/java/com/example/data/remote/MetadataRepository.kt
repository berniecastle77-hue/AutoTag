package com.example.data.remote

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.model.CoverArtOption
import com.example.model.LyricsResult
import com.example.model.MetadataSource
import com.example.model.TrackMatchResult
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

class MetadataRepository {

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val req = chain.request().newBuilder()
                .header("User-Agent", "AutoTagAndroid/1.0 (https://autotag.app)")
                .build()
            chain.proceed(req)
        }
        .build()

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val itunesApi: ITunesApi = Retrofit.Builder()
        .baseUrl("https://itunes.apple.com/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(ITunesApi::class.java)

    private val musicBrainzApi: MusicBrainzApi = Retrofit.Builder()
        .baseUrl("https://musicbrainz.org/ws/2/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(MusicBrainzApi::class.java)

    private val lrcLibApi: LrcLibApi = Retrofit.Builder()
        .baseUrl("https://lrclib.net/api/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(LrcLibApi::class.java)

    suspend fun searchTrackMetadata(query: String): List<TrackMatchResult> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return@withContext emptyList()

        coroutineScope {
            val itunesDeferred = async {
                runCatching { searchITunes(cleanQuery) }.getOrDefault(emptyList())
            }
            val mbDeferred = async {
                runCatching { searchMusicBrainz(cleanQuery) }.getOrDefault(emptyList())
            }
            val itunesList = itunesDeferred.await()
            val mbList = mbDeferred.await()
            (itunesList + mbList)
                .distinctBy { "${it.title.lowercase()}|${it.artist.lowercase()}|${it.album.lowercase()}" }
        }
    }

    suspend fun searchCoverArt(query: String): List<CoverArtOption> = withContext(Dispatchers.IO) {
        val matches = searchTrackMetadata(query)
        matches.mapNotNull { match ->
            val big = match.coverUrl ?: return@mapNotNull null
            val small = match.coverUrlSmall ?: big
            CoverArtOption(
                id = "${match.source.name}_${match.id}",
                title = match.album.ifBlank { match.title },
                subtitle = "${match.artist} • ${match.source.label}",
                imageUrl = big,
                thumbnailUrl = small,
                source = match.source
            )
        }.distinctBy { it.imageUrl }
    }

    suspend fun searchLyrics(
        query: String,
        trackName: String = "",
        artistName: String = ""
    ): List<LyricsResult> = withContext(Dispatchers.IO) {
        val results = mutableListOf<LyricsResult>()

        if (trackName.isNotBlank() && artistName.isNotBlank()) {
            runCatching {
                val exact = lrcLibApi.getExactLyrics(trackName.trim(), artistName.trim())
                dtoToLyricsResult(exact)
            }.getOrNull()?.let { if (it.preferredLyrics.isNotBlank()) results.add(it) }
        }

        val effectiveQuery = query.ifBlank { "$artistName $trackName".trim() }
        if (effectiveQuery.isNotBlank()) {
            runCatching {
                lrcLibApi.searchLyrics(effectiveQuery)
                    .mapNotNull(::dtoToLyricsResult)
                    .filter { it.preferredLyrics.isNotBlank() }
            }.getOrDefault(emptyList()).forEach { candidate ->
                if (results.none { it.id == candidate.id }) {
                    results.add(candidate)
                }
            }
        }
        results.sortedByDescending { it.hasSynced }
    }

    suspend fun downloadCoverBytes(url: String): Pair<ByteArray, String>? = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder().url(url).build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@runCatching null
                val rawBytes = response.body?.bytes() ?: return@runCatching null
                if (rawBytes.isEmpty()) return@runCatching null
                normalizeCoverImage(rawBytes)
            }
        }.getOrNull()
    }

    private fun normalizeCoverImage(rawBytes: ByteArray): Pair<ByteArray, String> {
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
            ?: return rawBytes to "image/jpeg"

        val maxDim = 1000
        val w = decoded.width
        val h = decoded.height
        val scaled = if (w > maxDim || h > maxDim) {
            val ratio = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
            val nw = (w * ratio).toInt().coerceAtLeast(1)
            val nh = (h * ratio).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, nw, nh, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 90, out)
        scaled.recycle()
        return out.toByteArray() to "image/jpeg"
    }

    private suspend fun searchITunes(query: String): List<TrackMatchResult> {
        val response = itunesApi.searchTracks(term = query)
        return response.results.mapNotNull { dto ->
            val title = dto.trackName?.trim().orEmpty()
            val artist = dto.artistName?.trim().orEmpty()
            if (title.isBlank() || artist.isBlank()) return@mapNotNull null

            val smallArt = dto.artworkUrl100?.replace("http://", "https://")
            val largeArt = smallArt?.replace("100x100bb", "800x800bb")
            val trackNum = when {
                dto.trackNumber != null && dto.trackCount != null && dto.trackCount > 0 ->
                    "${dto.trackNumber}/${dto.trackCount}"
                dto.trackNumber != null -> "${dto.trackNumber}"
                else -> ""
            }
            val discNum = when {
                dto.discNumber != null && dto.discCount != null && dto.discCount > 0 ->
                    "${dto.discNumber}/${dto.discCount}"
                dto.discNumber != null -> "${dto.discNumber}"
                else -> ""
            }

            TrackMatchResult(
                id = dto.trackId?.toString() ?: "${title}_${artist}",
                title = title,
                artist = artist,
                album = dto.collectionName.orEmpty(),
                albumArtist = dto.collectionArtistName?.ifBlank { artist } ?: artist,
                year = dto.releaseDate?.take(4).orEmpty(),
                trackNumber = trackNum,
                discNumber = discNum,
                genre = dto.primaryGenreName.orEmpty(),
                coverUrl = largeArt,
                coverUrlSmall = smallArt,
                durationMs = dto.trackTimeMillis ?: 0L,
                source = MetadataSource.ITUNES
            )
        }
    }

    private suspend fun searchMusicBrainz(query: String): List<TrackMatchResult> {
        val response = musicBrainzApi.searchRecordings(query = query)
        return response.recordings.mapNotNull { rec ->
            val title = rec.title.trim()
            val artist = rec.artistCredit.joinToString("") { credit ->
                (credit.name ?: credit.artist?.name.orEmpty()) + credit.joinphrase.orEmpty()
            }.trim()
            if (title.isBlank() || artist.isBlank()) return@mapNotNull null

            val primaryRelease = rec.releases.firstOrNull()
            val releaseId = primaryRelease?.id
            val year = (primaryRelease?.date ?: rec.firstReleaseDate).orEmpty().take(4)
            val genre = rec.tags
                .sortedByDescending { it.count ?: 0 }
                .firstOrNull()?.name
                ?.replaceFirstChar { it.uppercase() }
                .orEmpty()

            val coverUrl = releaseId?.let { "https://coverartarchive.org/release/$it/front-500" }
            val coverSmall = releaseId?.let { "https://coverartarchive.org/release/$it/front-250" }

            TrackMatchResult(
                id = rec.id,
                title = title,
                artist = artist,
                album = primaryRelease?.title.orEmpty(),
                albumArtist = artist,
                year = year,
                trackNumber = "",
                discNumber = "",
                genre = genre,
                coverUrl = coverUrl,
                coverUrlSmall = coverSmall,
                durationMs = rec.length ?: 0L,
                source = MetadataSource.MUSICBRAINZ,
                releaseId = releaseId
            )
        }
    }

    private fun dtoToLyricsResult(dto: LrcLibTrackDto): LyricsResult? {
        val plain = dto.plainLyrics.orEmpty().trim()
        val synced = dto.syncedLyrics.orEmpty().trim()
        if (plain.isBlank() && synced.isBlank()) return null
        return LyricsResult(
            id = dto.id.toString(),
            trackName = dto.trackName.orEmpty(),
            artistName = dto.artistName.orEmpty(),
            albumName = dto.albumName.orEmpty(),
            durationSec = dto.duration ?: 0.0,
            plainLyrics = plain,
            syncedLyrics = synced
        )
    }
}
