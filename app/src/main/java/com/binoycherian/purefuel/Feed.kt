package com.binoycherian.purefuel

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipInputStream

private const val FEED_URL = "https://donnees.roulez-eco.fr/opendata/instantane"

/** A failure with a message that can be shown as it is. */
internal class FeedException(message: String) : IOException(message)

internal fun franceNow(): LocalDateTime = LocalDateTime.now(ZoneId.of("Europe/Paris"))

internal fun readFeedZip(input: InputStream, now: LocalDateTime): List<Station> =
    ZipInputStream(input).use { zip ->
        var entry = zip.nextEntry
        while (entry != null && !entry.name.endsWith(".xml", true)) entry = zip.nextEntry
        if (entry == null) throw FeedException("The official price file was empty. Try again later.")
        val stations = parseStations(zip, now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.US)))
        if (stations.isEmpty()) throw FeedException("The official price file had no stations. Try again later.")
        stations
    }

internal fun checkStatus(code: Int) {
    if (code !in 200..299) throw FeedException("The government price service is unavailable ($code). Try again later.")
}

internal fun fetchStations(): List<Station> {
    val connection = URL(FEED_URL).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 20000
        connection.readTimeout = 45000
        connection.setRequestProperty("User-Agent", "PureFuel-Android/0.1")
        checkStatus(connection.responseCode)
        return readFeedZip(connection.inputStream, franceNow())
    } finally {
        connection.disconnect()
    }
}
