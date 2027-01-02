# PureFuel

A free, privacy-first fuel price finder for Android.

PureFuel is being built to help drivers in France quickly compare nearby fuel prices using public station data.

## Principles

- No ads, ever.
- No account required.
- No analytics or tracking.
- Location is requested only when the user asks to find nearby stations.
- No invented fuel prices: prices must come from a public source and display their update time.

## Features

- Dark (default) or light appearance, switched under About
- Nearby stations with official prices, sorted **Cheapest**, **Closest** or **Best value**, with your choice remembered
- Search radius of 5, 10, 20 or 50 km
- Several vehicle profiles, each with its own fuel; tap to switch
- Always-visible home map with fuel-price markers and your position (MapLibre, OpenFreeMap, OpenStreetMap data)
- Optional station brand/name/operator matching from OpenStreetMap, with a generic fuel icon and address fallback
- Directions opened in your map app
- Old prices flagged; add, edit and remove vehicles
- Optional consumption and usual fill per vehicle, to rank stations by real cost including the drive there and back
- Portrait and landscape layouts
- 15 languages (English, French, Spanish, German, Italian, Dutch, Portuguese, Polish, Romanian, Ukrainian, Chinese, Japanese, Hindi, Malayalam, Tamil); follows the phone's language
- Trip planner: enter a destination and your fuel level to see the route and where to refill, within 2 km of the road (search and routing by IGN's Géoplateforme).
- Search a place: see the cheapest stations around any town or address in France (search by IGN's Géoplateforme).
- Electric vehicles in the trip planner: fast-charger stops from the national IRVE data, charging to 80 %, with estimated times.

## Build

```sh
./gradlew assembleDebug            # debug APK
./gradlew assembleRelease bundleRelease
```

Release builds are signed only when `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD` are all set. In GitHub Actions, add `ANDROID_KEYSTORE_BASE64` plus the last three as repository secrets.

## Tests

| Command | Covers |
| --- | --- |
| `./gradlew testDebugUnitTest` | Feed parsing and download, encoding, closures, shortages, sorting, radius, search and cache states, map data |
| `./gradlew connectedDebugAndroidTest` | Adding, switching and removing vehicles, landscape, large text, results, empty and loading states, map screen, About, JSON cache |

Real GPS reception, the permission dialog, the live feed and the map app still need checking on a phone.

Emulator tests run in GitHub Actions on Android 14 to 17 (API 34 to 37).

## Data source

The intended source for French fuel prices is the official French government open-data publication:
https://www.prix-carburants.gouv.fr/rubrique/opendata/


## Live fuel data

PureFuel downloads the official French government instant fuel-price feed:
https://donnees.roulez-eco.fr/opendata/instantane

The feed is a ZIP containing XML. On first launch, PureFuel downloads it directly from the government source, parses it on the phone and saves validated station data as a local JSON cache. No backend is involved; optional station-name matching uses OpenStreetMap as described below.

On later launches, saved prices are available immediately. The app refreshes the cache automatically when it is missing or at least one hour old, both on launch and on Find nearby fuel or Refresh. The official feed changes about every 10 minutes. If the network is unavailable, the last valid cache remains available. A failed or empty download never replaces good cached data. The cache and its update timestamp stay in the app's private storage.

The app reads station coordinates, prices, price update timestamps and reported stock-outs on-device. Prices are attributed to the station's declared update time; a feed download time is not presented as the price update time.

The official dataset does not publish station brand/name. PureFuel therefore makes one best-effort, area-based lookup to OpenStreetMap (repeated only after moving more than 10 km or after 7 days; 12 hours if no name was found) and matches nearby fuel POIs to official station coordinates within 150 metres. When OSM has a name, brand or operator, it is shown; otherwise the app falls back to the city/address and a generic fuel-pump icon. OSM identity is never used for prices and is not guaranteed to be complete or current. The lookup centre is rounded to roughly 1 km before it is sent. See the [privacy policy](https://github.com/BinoyCherian/privacy-policies/blob/main/purefuel/privacy-policy.md) for details.

Results can be sorted by price or distance within 5, 10, 20 or 50 km.

## Multiple vehicles

Add separate vehicle profiles (car, motorcycle, van, truck or camper), assign each a fuel type, and tap a profile to switch. Profiles and the selected vehicle are stored locally on the device. Nearby results are recalculated for the selected vehicle's fuel type.

## Documentation

See [docs](docs/README.md) for the Terms of Use and privacy policy.

## Licence

Copyright (c) 2026 Binoy Cherian. All rights reserved. See [LICENSE](LICENSE).
