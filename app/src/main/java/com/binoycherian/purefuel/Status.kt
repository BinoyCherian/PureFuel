package com.binoycherian.purefuel

/** What the line under the main button says; the words are chosen when it is drawn. */
internal sealed interface Status {
    data object Intro : Status
    data object PermissionDenied : Status
    data object LocationOff : Status
    data object Locating : Status
    data object NoFix : Status
    data object LoadingPrices : Status
    data object NoPrices : Status
    data object Downloading : Status
    data object DownloadFailed : Status
    data object EmptyFile : Status
    data object NoStations : Status
    data object Paused : Status
    data class Unavailable(val code: Int) : Status
    data class Saved(val millis: Long) : Status
    data class PricesUpdated(val millis: Long) : Status
    data class Downloaded(val count: Int, val millis: Long) : Status
    data class UpdateFailed(val millis: Long) : Status
}
