package com.binoycherian.purefuel

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun saved(millis: Long) = SimpleDateFormat("d MMM, HH:mm", Locale.getDefault()).format(Date(millis))

@Composable
internal fun statusText(status: Status): String = when (status) {
    Status.Intro -> stringResource(R.string.status_intro)
    Status.PermissionDenied -> stringResource(R.string.status_permission)
    Status.LocationOff -> stringResource(R.string.status_location_off)
    Status.Locating -> stringResource(R.string.status_locating)
    Status.NoFix -> stringResource(R.string.status_no_fix)
    Status.LoadingPrices -> stringResource(R.string.status_loading_prices)
    Status.NoPrices -> stringResource(R.string.status_no_prices)
    Status.Downloading -> stringResource(R.string.status_downloading)
    Status.DownloadFailed -> stringResource(R.string.status_download_failed)
    Status.EmptyFile -> stringResource(R.string.status_empty_file)
    Status.NoStations -> stringResource(R.string.status_no_stations)
    Status.Paused -> stringResource(R.string.status_paused)
    is Status.Unavailable -> stringResource(R.string.status_unavailable, status.code)
    is Status.Saved -> stringResource(R.string.status_saved, saved(status.millis))
    is Status.PricesUpdated -> stringResource(R.string.status_prices_updated, saved(status.millis))
    is Status.Downloaded -> stringResource(R.string.status_downloaded, status.count, saved(status.millis))
    is Status.UpdateFailed -> stringResource(R.string.status_update_failed, saved(status.millis))
}
