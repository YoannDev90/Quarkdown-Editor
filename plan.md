# Quarkdown Android — Plan de travail

> Handoff pour agent suivant. Projet perso : éditeur Quarkdown/Markdown pour Android.
> Emplacement : `~/Documents/GitHub/quarkdown-android/` (créé, build Gradle initialisé).

## Décisions utilisateur (confirmées)

| Sujet | Décision |
|---|---|
| Emplacement | `~/Documents/GitHub/quarkdown-android/` |
| Coloration syntaxique | **tree-sitter** (grammaires Quarkdown existantes) |
| minSdk | **26** |
| Cible | Projet **perso** (pas de Play Store/F-Droid pour l'instant) |
| Licence | GPL-3.0 (imposée par Quarkdown) |
| Langue UI | FR (défaut) / pas de i18n pour l'instant |

## Contexte

Éditeur `.qd` (Quarkdown) + `.md` sur Android, en Kotlin + Jetpack Compose.
Quarkdown est écrit en Kotlin/JVM → compilateur et LSP **embarquables in-process** dans l'app (point clé de l'archi).

Fonctionnalités voulues : éditeur, coloration syntaxique, LSP (completions/hover/diagnostics), preview.

---

## Constats techniques (vérifiés sur machine + GitHub, 2026-10-11)

### Compilateur embarquable
- Jars Quarkdown **2.5.1** installés dans `/opt/quarkdown/lib/` : `quarkdown-core.jar` (4.6 Mo), `quarkdown-markdown.jar`, `quarkdown-html.jar`, `quarkdown-stdlib.jar`, `quarkdown-lsp.jar`, + deps (flexmark, lsp4j, better-parse, colormath, ktor-http, okio, kotlinx-serialization…).
- Bytecode **Java 17** (major 61) → dexé par D8, tourne sur Android.
- **Modules KMP** : `quarkdown-core` et `quarkdown-stdlib` sont en Kotlin Multiplatform (`commonMain`) mais seul le target JVM est déclaré. Le code est portable.
- Seules **2 classes** référencent `java.awt` :
  - `com/quarkdown/core/misc/font/resolver/JVMFontFamilyResolver.class` (GraphicsEnvironment)
  - `com/quarkdown/core/misc/color/decoder/ColorDecoderUtilsKt.class` (java.awt.Color)
  → `NoClassDefFoundError` si ces chemins sont touchés. Contournement : try/catch + dégradation + éventuellement stub.
- Pas de `ProcessBuilder`/`javax.script`/`sun.misc` dans core/markdown/html/stdlib/lsp.
- **Pas publié sur Maven Central** (groupe `com.quarkdown` introuvable) → jars copiés en `app/libs/` via `fileTree`.
- Licence **GPL-3.0**.

### Pipeline de compilation
- `quarkdown compile --pipe` imprime le HTML rendu sur stdout (mode in-memory).
- `PipelineExecutionStrategy.execute(pipeline) → OutputResource`.
- HTML généré référence des assets relatifs : `./theme/theme.css`, `./lib/highlight.js/…`, `./script/quarkdown.min.js`, KaTeX (via `ThirdPartyLibrary$KaTeX`).
- Assets natifs du runtime : `/opt/quarkdown/lib/html/lib/` (katex, highlight.js, bootstrap-icons…).
- `quarkdown compile <file> --render=html --out <dir>` → produit `index.html` + `lib/` + `theme/` + `script/`.
- Math (KaTeX) et mermaid : KaTeX bundlable offline ; mermaid/node/network dégradés sur Android.

### LSP in-process
- `QuarkdownLanguageServer(quarkdownDirectory: File?, executor, onExit)` implémente `LanguageServer` (LSP4J).
- Constructeur attend un dossier **contenant `docs/`** pour le catalogue de fonctions (completions/hover).
- Caps : completion (triggers `.`, `[`, `:`), hover, semantic tokens, on-type formatting `\n`, sync **Full**.
- **Approche retenue** : pas de stdio/JSON-RPC → on implémente `LanguageClient` en Kotlin, on appelle `server.textDocumentService.didOpen/didChange/completion/hover` directement (méthodes retournent `CompletableFuture`).
- Catalogue docs : `/opt/quarkdown/docs/quarkdown-stdlib/` (~3.8 Mo, 202 pages HTML) à bundler en assets → extrait vers `filesDir` au 1er lancement.
- LSP4J + Gson compatibles Android.

### Tree-sitter (pour la coloration)
- Bindings officiels : **`io.github.tree-sitter:ktreesitter-android:0.25.1`** (AAR, JNI, support Android confirmé — artifact distinct de `ktreesitter` JVM).
- `Language(language: Any)` côté Android attend un **`Long` = pointeur `TSLanguage*`**.
- Grammaires Quarkdown (rev `3633ab4`, sources C déjà dans le repo local) :
  - `zed-quarkdown/grammars/quarkdown/tree-sitter-quarkdown/src/` : `parser.c` (LANGUAGE_VERSION **14**), `scanner.c`, `tree_sitter/{parser.h,alloc.h,array.h}`
  - `zed-quarkdown/grammars/quarkdown/tree-sitter-quarkdown-inline/src/` : idem
  - Symboles externes disambigués (`tree_sitter_quarkdown_external_scanner_*` vs `tree_sitter_quarkdown_inline_external_scanner_*`) → **les deux peuvent cohabiter dans un seul `.so`**.
- ABI 14 < ktreesitter 0.25.x (supporte 13–15) → compatible.
- Requêtes existantes à réutiliser :
  - `zed-quarkdown/grammars/quarkdown/tree-sitter-quarkdown/queries/highlights.scm` (block ; inclut captures Quarkdown : `qcmd_marker`, `qcmd_name`, `qcmd_param_key`…)
  - `…/tree-sitter-quarkdown-inline/queries/highlights.scm` (inline : emphasis, links, code_span…)
  - `injections.scm` : inline injecté dans `(inline)` et `(pipe_table_cell)` du block.
- Nœuds block utiles : `fenced_code_block`, `code_fence_content`, `inline`, `qcmd_*`.

### Environnement de build (machine)
- JDK **21** (OpenJDK).
- Android SDK via mise : `$ANDROID_HOME=/home/yoann/.local/share/mise/installs/android-sdk/23.0`
  - platforms : `android-35`, `android-37.0` → **compileSdk 37**
  - build-tools : 34.0.0, 36.0.0, 37.0.0
  - **NDK 27.0.12077973**
- Gradle : via mise shim ; wrapper posé sur **9.5.1** (comme `keyguard-app`).
- Référence de projet Android déjà fonctionnelle sur la machine : `~/Documents/GitHub/keyguard-app/` (AGP 9.3.1, Kotlin 2.4.10, compileSdk 37, minSdk 26, NDK 27) → **calquer les versions dessus**.

### Versions retenues (`gradle/libs.versions.toml` déjà écrit)
- AGP **9.3.1**, Kotlin **2.4.20** (≥ 2.4.20 exigé par metadata des jars Quarkdown), Compose BOM **2026.09.00**, core-ktx 1.19.0, activity-compose 1.13.0, lifecycle 2.11.0, ktreesitter-android 0.25.1.

---

## Architecture cible

```
quarkdown-android/
├─ settings.gradle.kts          ✅ écrit
├─ build.gradle.kts             ✅ écrit
├─ gradle.properties            ✅ écrit
├─ gradle/
│  ├─ libs.versions.toml        ✅ écrit
│  └─ wrapper/gradle-wrapper.properties  ✅ écrit (jar wrapper à régénérer)
└─ app/
   ├─ build.gradle.kts          ⬜ à écrire (application + ndkVersion + cmake)
   ├─ proguard-rules.pro        ⬜
   ├─ libs/                     ⬜ jars quarkdown copiés depuis /opt/quarkdown/lib
   ├─ src/main/
   │  ├─ AndroidManifest.xml    ⬜
   │  ├─ res/values/strings.xml, themes.xml  ⬜
   │  ├─ cpp/
   │  │  ├─ CMakeLists.txt      ⬜ → libquarkdown-ts.so
   │  │  ├─ quarkdown_ts_jni.c  ⬜ JNI : tree_sitter_quarkdown() / _inline()
   │  │  └─ grammars/
   │  │     ├─ block/           ⬜ copier tree-sitter-quarkdown/src/* ici
   │  │     └─ inline/          ⬜ copier tree-sitter-quarkdown-inline/src/* ici
   │  ├─ assets/
   │  │  ├─ queries/highlights.scm, highlights_inline.scm  ⬜ adaptées
   │  │  ├─ html-lib/           ⬜ phase 3 (katex, highlight.js…)
   │  │  └─ qd-docs/            ⬜ phase 4 (docs stdlib pour LSP)
   │  └─ java/com/quarkdown/android/
   │     ├─ MainActivity.kt     ⬜
   │     ├─ ui/editor/EditorScreen.kt      ⬜ BasicTextField2 + preview toggle
   │     ├─ highlight/QuarkdownHighlighter.kt  ⬜ ktreesitter → AnnotatedString
   │     ├─ treesitter/Native.kt           ⬜ external funs + loadLibrary
   │     └─ util/               ⬜ (offset UTF-16↔byte, etc.)
   └─ (phase 3+) compiler/, lsp/, preview/, doc/
```

---

## Étapes

### Phase 1 — Squelette Compose ✅ FAIT (2026-10-11)
1. ✅ `app/build.gradle.kts` — AGP 9 intégré Kotlin (pas de plugin `kotlin.android`), namespace `com.quarkdown.android`, minSdk 26, compileSdk 37, targetSdk 36, ndkVersion `27.0.12077973`, cmake stub, ABI `arm64-v8a`/`x86_64`, deps Compose BOM + ktreesitter + `fileTree libs`
2. ✅ `AndroidManifest.xml` — 1 activity `MainActivity`, theme Material3 Light.NoActionBar
3. ✅ `MainActivity.kt` + `ui/theme/Theme.kt` (light/dark basique)
4. ✅ `EditorScreen.kt` — `BasicTextField2` (via `TextField` Compose) multi-line, état dans ViewModel
5. ✅ `EditorViewModel.kt` — load/save debounce 500 ms vers `filesDir/documents/document.qd`
6. ✅ `strings.xml` (`app_name` = "Quarkdown"), `themes.xml`
7. ✅ Wrapper jar copié depuis keyguard-app (Gradle 9.5.1)
8. ✅ **BUILD SUCCESSFUL** : `./gradlew :app:assembleDebug`

### Phase 2 — Tree-sitter (EN COURS, validé technique)
1. Copier les sources C des grammaires :
   - `cp -r zed-quarkdown/grammars/quarkdown/tree-sitter-quarkdown/src/* app/src/main/cpp/grammars/block/`
   - `cp -r zed-quarkdown/grammars/quarkdown/tree-sitter-quarkdown-inline/src/* app/src/main/cpp/grammars/inline/`
2. `CMakeLists.txt` : `add_library(quarkdown-ts SHARED quarkdown_ts_jni.c grammars/block/src/parser.c grammars/block/src/scanner.c grammars/inline/src/parser.c grammars/inline/src/scanner.c)` + `find_library(log-lib log)` + link `log` ; include dirs par grammaire.
3. `quarkdown_ts_jni.c` : exports JNI
   - `Java_com_quarkdown_android_treesitter_Native_quarkdownLanguage` → `(jlong)tree_sitter_quarkdown()`
   - `Java_com_quarkdown_android_treesitter_Native_quarkdownInlineLanguage` → `(jlong)tree_sitter_quarkdown_inline()`
   (noms exacts à ajuster selon la classe Kotlin).
4. `Native.kt` : `object Native { init { System.loadLibrary("quarkdown-ts") }; external fun quarkdownLanguage(): Long; external fun quarkdownInlineLanguage(): Long }`.
5. `QuarkdownHighlighter.kt` :
   - 2 `Parser` (block + inline), 2 `Query` chargées depuis `assets/queries/*.scm` (adapter les captures helix → palette Compose : `@markup.heading.1` etc.).
   - À chaque frappe : reconstruire le texte, parser block, puis pour les nœuds `(inline)` parser le sous-texte avec la grammaire inline (injection) ; exécuter les queries ; produire `AnnotatedString` avec `SpanStyle` (couleurs Material `ColorScheme`).
   - Offset mapping pour `VisualTransformation` (UTF-16 Compose ↔ byte/UTF-8 tree-sitter : attention, conversions nécessaires via `Point`/byte ranges).
   - Perf : reparse incrémental via `Parser.parse(text, oldTree, InputEdit)` sur frappe (debounce non requis si rapide).
6. Brancher dans `EditorScreen` : `visualTransformation = QuarkdownHighlightTransformation(...)`.
7. Test manuel sur `~/Documents/GitHub/Quarkdown/test.qd` (coller le contenu).
8. Build + vérif couleurs sur émulateur/appareil.

### Phase 3 — Compilateur embarqué + preview (À FAIRE)
1. Copier jars nécessaires depuis `/opt/quarkdown/lib/` vers `app/libs/` : `quarkdown-*.jar`, flexmark*, better-parse, colormath, kotlinx-serialization*, ktor-http, okio, kermit, ksoup, bibliographer, emoji-kt, antlr4-runtime, etc. (itérer jusqu'à ce que D8 ne reclame plus de classes ; ou copier tout le dossier et laisser R8 strip).
2. `app/build.gradle.kts` : `implementation(fileTree(mapOf("dir" to "libs", "include" to ["*.jar"])))`.
3. `QdCompiler.kt` : construire le Pipeline (source → HTML), sortir dans `cacheDir/preview/<id>/`, wrapper try/catch sur `java.awt`/features non supportés (message d'erreur dans l'UI).
4. Assets runtime : copier `/opt/quarkdown/lib/html/lib/` → `assets/html-lib/`, extraire au 1er lancement (ou servir via `WebViewAssetLoader`).
5. `PreviewScreen.kt` : WebView chargant `file://` ou asset loader ; recompile debounce ~500 ms sur édition ; toggle éditeur/preview (type SlidingPane ou tabs).
6. Risques : R8 vs jars quarkdown (keep rules) ; perfs de recompilation → debounce + dispatcher dédié ; fallback preview markdown simple si trop lent.

### Phase 4 — LSP in-process (À FAIRE)
1. Bundler `docs/quarkdown-stdlib` → `assets/qd-docs/`, extraire vers `filesDir/quarkdown-install/` (contenant `docs/`).
2. `QdLanguageService.kt` : instancier `QuarkdownLanguageServer(File(filesDir/"quarkdown-install"))`, implémenter `AndroidLanguageClient` (publishDiagnostics → état UI, logMessage → Log).
3. `initialize` + `didOpen`/`didChange` (Full sync) sur chaque frappe (debounce) ; `completion(document, position)` → liste `CompletionItem` (label, doc, insertText) affichée via popup Compose ; `hover` → tooltip ; diagnostics → soulignements colorés dans l'éditeur.
4. Aligner positions LSP (UTF-16, par défaut) avec l'éditeur.
5. (Option) semantic tokens du LSP en complément de la coloration tree-sitter.

### Phase 5 — Finitions (À FAIRE)
- SAF : ouvrir/exporter `.qd` via `ActivityResultContracts.OpenDocument`/`CreateDocument` (DocumentFile).
- Liste des documents récents (Room ou DataStore).
- Export HTML (partage), export PDF via `WebView.printToPdf()`.
- Thème sombre / dynamique (Material You).
- Réglages (taille police éditeur, debounce preview…).

---

## Risques connus

| Risque | Impact | Mitigation |
|---|---|---|
| `java.awt` dans core (fonts/colors) | Crash si fonction `.font`/couleur exotique utilisée | try/catch par feature, message en preview, stub si besoin |
| R8 vs jars quarkdown | Build cassé / classes manquantes | keep rules minimales ; itérer ; debug non-shrinké pendant dev |
| Requêtes highlights.scm helix → Compose | Captures non mappées → pas de couleur | Mapper manuellement la palette ; priorité headings/code/qcmd |
| UTF-16 ↔ byte tree-sitter | Décalage coloration | Conversion via Point/byteRange, tests sur accents/emoji (FR !) |
| Perf preview compilation | UI lag | Debounce 500 ms, coroutine `Dispatchers.IO`, cancel |
| Grammar ABI / ktreesitter | Crash au load | ABI 14 ok avec 0.25.x ; vérifier version si upgrade |
| Taille APK | ~30–40 Mo | OK perso ; R8 + strip assets inutilisés |

## Commandes utiles

```bash
# Version Quarkdown installée
quarkdown --version   # 2.5.1

# Lancer un build debug
cd ~/Documents/GitHub/quarkdown-android && ./gradlew :app:assembleDebug

# Document de test
cat ~/Documents/GitHub/Quarkdown/test.qd

# LSP manuel (desktop, pour référence de comportement)
echo '' | timeout 5 quarkdown language-server
```

## Fichiers déjà créés (état au handoff)

- `settings.gradle.kts`, `build.gradle.kts` (racine, plugins `apply false`), `gradle.properties`
- `gradle/libs.versions.toml` (versions ci-dessus)
- `gradle/wrapper/gradle-wrapper.properties` (Gradle 9.5.1 — **jar wrapper non généré**)
- Dossiers vides : `app/src/main/cpp/grammars/{block,inline}`, `app/src/main/assets/queries`, `app/src/main/java/com/quarkdown/android/{ui/editor,highlight,treesitter,util}`

**Prochaine action concrète** : écrire `app/build.gradle.kts` + Manifest + MainActivity/EditorScreen (fin phase 1), puis copier les grammaires C et écrire CMake + JNI (phase 2).
