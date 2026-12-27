# PureFuel

A free, privacy-first fuel price finder for Android.

PureFuel is being built to help drivers in France quickly compare nearby fuel prices using public station data.

## Principles

- No ads, ever.
- No account required.
- No analytics or tracking.
- Location is requested only when the user asks to find nearby stations.
- No invented fuel prices: prices must come from a public source and display their update time.

## Current status

The first commit establishes the Android app foundation and a simple single-screen interface. Live station data and map navigation are not connected yet.

## Build

Open this repository in Android Studio and sync the Gradle project. The project uses Kotlin and Jetpack Compose.

## Data source

The intended source for French fuel prices is the official French government open-data publication:
https://www.prix-carburants.gouv.fr/rubrique/opendata/
