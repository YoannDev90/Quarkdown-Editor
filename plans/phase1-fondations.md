# Sous-plan 1 — Fondations (Phase 1)

> Bloquant : les sous-plans 2/3/4 dépendent de ce squelette.
> Objectif : `./gradlew :app:assembleDebug` passe, éditeur basique fonctionnel.

## Fichiers à créer/ modifier (propriétaire exclusif)

1. **`app/build.gradle.kts`**
   - plugins : `com.android.application`, `org.jetbrains.kotlin.plugin.compose`, kotlin android
   - namespace / applicationId : `com.quarkdown.android`
   - compileSdk 37, minSdk 26, targetSdk 36
   - `ndkVersion = "27.0.12077973"`
   - `externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }` — **commenter/charger conditionnellement** si le CMake n'existe pas encore (sous-plan 2 le crée) : soit un stub CMakeLists minimal vide, soit garder le bloc mais fournir un CMakeLists provisoire `add_library(quarkdown-ts SHARED empty.c)` + empty.c placeholder (le sous-plan 2 le remplacera). **Préférer le stub** pour ne pas bloquer.
   - ABI filters : `arm64-v8a`, `x86_64`
   - deps via version catalog (déjà dans `gradle/libs.versions.toml`) : core-ktx, activity-compose, lifecycle-runtime-compose/viewmodel-compose, compose BOM (ui, ui-tooling-preview, foundation, material3), ktreesitter-android
   - `buildFeatures { compose = true }`
   - **Prévoir déjà** : `implementation(fileTree(mapOf("dir" to "libs", "include" to ["*.jar"])))` (sous-plan 3 y déposera les jars sans toucher ce fichier) + `sourceSets` assets default
   - debuggable, signing default debug

2. **`app/proguard-rules.pro`** : vide avec commentaires (R8 désactivé en debug).

3. **`app/src/main/AndroidManifest.xml`** : `<application android:label="@string/app_name" android:theme="@style/Theme.Quarkdown" android:supportsRtl="true">` + une seule activity `MainActivity` (exported, launcher intent).

4. **`app/src/main/res/values/strings.xml`** : `app_name` = `Quarkdown`.
   **`app/src/main/res/values/themes.xml`** : `Theme.Quarkdown` parent `android:Theme.Material.Light.NoActionBar` (ou Material3 via compose material3 activity theme — utiliser `Theme.Quarkdown` DayNight si facile, sinon Light.NoActionBar suffit pour Compose).

5. **`app/src/main/java/com/quarkdown/android/MainActivity.kt`** : `ComponentActivity`, `setContent { QuarkdownTheme { EditorScreen() } }`. Créer un thème Compose minimal `ui/theme/Theme.kt` (`MaterialTheme` light/dark ColorScheme basiques, pas de dynamic color pour l'instant).

6. **`app/src/main/java/com/quarkdown/android/ui/editor/EditorViewModel.kt`**
   - StateFlow `text: String` (mutableStateOf ou StateFlow)
   - charge au start depuis `filesDir/documents/document.qd` (créer le dossier)
   - autosave debounce 500 ms via `viewModelScope` + `Dispatchers.IO`, file `document.qd`

7. **`app/src/main/java/com/quarkdown/android/ui/editor/EditorScreen.kt`**
   - `BasicTextField2` multi-line + scroll + `TextFieldDecorationBox` simple (hint "Commencez à écrire…")
   - **Points d'extension clairement marqués** pour les autres sous-plans (comments `// EXTENSION:`) :
     - paramètre `visualTransformation: VisualTransformation = VisualTransformation.None` (sous-plan 2 branchera la coloration ici ou via un wrapper)
     - zone pour bouton/toggle Preview (sous-plan 3)
     - slot overlay pour diagnostics (sous-plan 4) — laisser un `Box` parent avec comment
   - bouton action bar "Enregistré"/état de sauvegarde optionnel simple

8. **Wrapper** : régénérer `gradle/wrapper/gradle-wrapper.jar` via `gradle wrapper --gradle-version 9.5.1` (gradle via mise shim). Si `gradle` indisponible dans le PATH du subagent, tenter `mise x -- gradle wrapper ...` ou laisser une note.

## Validation
- `./gradlew :app:assembleDebug` dans `~/Documents/GitHub/quarkdown-android/`
- ANDROID_HOME : `/home/yoann/.local/share/mise/installs/android-sdk/23.0` (si absent du PATH, l'exporter dans la commande gradle)
- Ne pas casser les fichiers racine déjà écrits (settings.gradle.kts, libs.versions.toml) sauf ajustement mineur de catalog si une dep manque.

## Hors scope
Tree-sitter, jars quarkdown, preview, LSP — uniquement le squelette + stub CMake si nécessaire.
