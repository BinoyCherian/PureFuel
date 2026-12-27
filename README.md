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

- Nearby stations with official prices, sorted **Cheapest** or **Closest**
- Search radius of 5, 10, 20 or 50 km
- Several vehicle profiles, each with its own fuel; tap to switch
- Station location opened in your map app
- Portrait and landscape layouts

## Build

```sh
./gradlew assembleDebug            # debug APK
./gradlew assembleRelease bundleRelease
```

Release builds are signed only when `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD` are all set. In GitHub Actions, add `ANDROID_KEYSTORE_BASE64` plus the last three as repository secrets.

## Tests

| Command | Covers |
| --- | --- |
| `./gradlew testDebugUnitTest` | Feed parsing, encoding, closures, shortages, sorting, radius |
| `./gradlew connectedDebugAndroidTest` | Adding, switching and removing vehicles, saved selection, landscape, result sorting and radius, About |

Real GPS reception, the permission dialog, the live feed and the map app still need checking on a phone.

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
