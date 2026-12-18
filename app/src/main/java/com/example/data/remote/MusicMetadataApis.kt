package com.example.data.remote

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.GET
import retrofit2.http.Query

@JsonClass(generateAdapter = true)
data class ITunesSearchResponse(
    val resultCount: Int = 0,
    val results: List<ITunesTrackDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class ITunesTrackDto(
    val trackId: Long? = null,
    val trackName: String? = null,
    val artistName: String? = null,
    val collectionName: String? = null,
    val collectionArtistName: String? = null,
    val releaseDate: String? = null,
    val primaryGenreName: String? = null,
    val trackNumber: Int? = null,
    val trackCount: Int? = null,
    val discNumber: Int? = null,
    val discCount: Int? = null,
    val trackTimeMillis: Long? = null,
    val artworkUrl100: String? = null
)

interface ITunesApi {
    @GET("search")
    suspend fun searchTracks(
        @Query("term") term: String,
        @Query("entity") entity: String = "song",
        @Query("limit") limit: Int = 15
    ): ITunesSearchResponse
}

@JsonClass(generateAdapter = true)
data class MusicBrainzSearchResponse(
    val recordings: List<MbRecordingDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class MbRecordingDto(
    val id: String = "",
    val title: String = "",
    val length: Long? = null,
    @Json(name = "first-release-date") val firstReleaseDate: String? = null,
    @Json(name = "artist-credit") val artistCredit: List<MbArtistCreditDto> = emptyList(),
    val releases: List<MbReleaseDto> = emptyList(),
    val tags: List<MbTagDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class MbArtistCreditDto(
    val name: String? = null,
    val joinphrase: String? = null,
    val artist: MbArtistDto? = null
)

@JsonClass(generateAdapter = true)
data class MbArtistDto(
    val id: String? = null,
    val name: String? = null
)

@JsonClass(generateAdapter = true)
data class MbReleaseDto(
    val id: String? = null,
    val title: String? = null,
    val date: String? = null,
    @Json(name = "track-count") val trackCount: Int? = null
)

@JsonClass(generateAdapter = true)
data class MbTagDto(
    val count: Int? = null,
    val name: String? = null
)

interface MusicBrainzApi {
    @GET("recording/")
    suspend fun searchRecordings(
        @Query("query") query: String,
        @Query("fmt") fmt: String = "json",
        @Query("limit") limit: Int = 10
    ): MusicBrainzSearchResponse
}

@JsonClass(generateAdapter = true)
data class LrcLibTrackDto(
    val id: Long = 0L,
    val trackName: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    val duration: Double? = null,
    val instrumental: Boolean? = null,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null
)

interface LrcLibApi {
    @GET("search")
    suspend fun searchLyrics(
        @Query("q") query: String
    ): List<LrcLibTrackDto>

    @GET("get")
    suspend fun getExactLyrics(
        @Query("track_name") trackName: String,
        @Query("artist_name") artistName: String,
        @Query("album_name") albumName: String? = null
    ): LrcLibTrackDto
}
