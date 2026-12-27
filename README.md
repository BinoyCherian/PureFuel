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


## Live fuel data

PureFuel downloads the official French government instant fuel-price feed:
https://donnees.roulez-eco.fr/opendata/instantane

The feed is a ZIP containing XML. The app reads station coordinates, prices, price update timestamps and reported stock-outs on-device. Prices are attributed to the station's declared update time; a feed download time is not presented as the price update time.

The official dataset does not publish station brand/name, so PureFuel displays the city and address rather than inventing a brand.

Results can be sorted by price or distance within 5, 10, 20 or 50 km.

## Multiple vehicles

Add separate vehicle profiles (car, motorcycle, van, truck or camper), assign each a fuel type, and tap a profile to switch. Profiles and the selected vehicle are stored locally on the device. Nearby results are recalculated for the selected vehicle's fuel type.
