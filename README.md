# Dayplate

A native Android food diary, pantry, meal builder, and weight journal. Open this folder in Android Studio or use the included Gradle wrapper with JDK 17 and Android SDK Platform 35 / Build Tools 35.0.0. Minimum device version is Android 8.0 (API 26).

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

The installable debug APK is in `app/build/outputs/apk/debug/app-debug.apk`. With a connected Android device and USB debugging enabled, use `adb install -r app/build/outputs/apk/debug/app-debug.apk`.

## First use

1. In **Foods**, enter a USDA key under **API key**, or use the public, rate-limited demo key. Search for an ingredient, open a result, choose its quantity, and log it. Only a successful log adds a retrieved food to your permanent library. Search suggestions carry just the source, identifier, and name.
2. In **Today**, choose the diary date and set daily nutrient goals. Unreported values stay unknown. A partial total sums only the reported amounts. A diary entry retains its nutrition snapshot when you change a recipe or food.
3. In **Pantry**, mark ingredients in stock and assign tags. The initial protein plate uses primary protein, primary carb, and side vegetable. Add a food-specific cup measurement when your source supplies weight alone.
4. In **Meals**, edit or create templates. Select the scenario, nutrient goals, tolerances, and ingredient quantities to lock. Review projected daily totals and save a result as a recipe. Recipe ingredient quantities describe the whole batch. Finished weight is optional.
5. In **Weight**, record a dated measurement and notes. Tap a history entry or graph point to review or edit it.

## Nutrition sources and imports

Generic search uses the [USDA FoodData Central API](https://fdc.nal.usda.gov/api-guide/). **Auto** recognizes Dunkin’ queries and searches the guide linked from the [official nutrition page](https://www.dunkindonuts.com/nutrition/). Other brands can be imported from a downloaded PDF. Brand catalog retrieval holds full candidate records in memory for the search session. An explicit bulk import saves the selected foods without adding diary entries.

For a PDF import, choose a file and check the detected rows against the published table. The Dunkin’ profile reads positioned columns from its recognized landscape guide. Other tables use numeric-column mapping. Scans use bundled on-device text recognition. Table layouts, OCR errors, wrapped names and footnotes may require corrections. Ambiguous values such as “<1” require review. Confirm the printed units before importing. Reimporting an existing brand/product/serving skips the duplicate and retains edits.

The meal search uses practical portion increments, hard template bounds, and stocked tagged ingredients. A fixed search budget applies to large candidate sets. Alternatives show nutrient deviations and unknowns. An in-stock flag represents availability without an inventory quantity.

Library records and diary entries live in a private Room database. The database survives **Clear cache**. **Clear storage** and uninstall remove local records. This version keeps data on-device with Android backup disabled.
