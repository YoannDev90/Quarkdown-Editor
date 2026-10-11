# Sous-plan 3 — Compilateur embarqué + Preview (Phase 3)

> Prérequis : sous-plan 1. Indépendant du sous-plan 2.
> Objectif : compile in-process `.qd` → HTML, preview WebView, toggle éditeur/preview.

## Travaux

1. **Copier jars** : `/opt/quarkdown/lib/*.jar` → `app/libs/` (quarkdown-core, quarkdown-markdown, quarkdown-html, quarkdown-stdlib, + deps : flexmark*, better-parse, colormath, kotlinx-serialization*, ktor-http, okio, kermit, ksoup, bibliographer, emoji-kt, antlr4-runtime, lsp4j si utile…). Copier large d'abord, R8/debug non-shrinké. Vérifier présence : `ls /opt/quarkdown/lib/`.
   - Ne pas éditer `build.gradle.kts` : le `fileTree` est déjà prévu en phase 1 (vérifier qu'il pointe bien `libs`).

2. **`app/src/main/java/com/quarkdown/android/compiler/QdCompiler.kt`** :
   - API : `suspend fun compileToHtml(source: String, outDir: File): File` (retourne index.html)
   - Construire le pipeline Quarkdown in-process (source → OutputResource → écrire HTML + assets dans `outDir` sous `cacheDir/preview/<uuid>/`)
   - Wrapper try/catch sur `java.awt` (JVMFontFamilyResolver, ColorDecoderUtils) et features non supportées → `Result`/exception typée avec message FR pour l'UI
   - dispatcher `Dispatchers.IO`, cancellation via coroutine scope
   - Approche possible : répliquer ce que fait `PipelineExecutionStrategy.execute` / `quarkdown compile --pipe` ; explorer les jars si API exacte incertaine (jdap/`javap` ou sources dans `/opt/quarkdown`)

3. **Assets runtime** : copier `/opt/quarkdown/lib/html/lib/` → `app/src/main/assets/html-lib/` (katex, highlight.js, bootstrap-icons…). Au 1er lancement, extraire vers `filesDir/html-lib/` (ou servir via `WebViewAssetLoader` / `file:///android_asset/`). Adapter les chemins référencés par le HTML compilé (`./lib/…`, `./theme/…`, `./script/…`) si besoin (copier aussi `theme/` et `script/` depuis le runtime quarkdown si présents).

4. **`app/src/main/java/com/quarkdown/android/preview/PreviewScreen.kt`** :
   - `AndroidView(WebView)` chargeant le HTML compilé (asset loader ou file URL)
   - JS + DOM storage enabled, safe settings
   - state : loading / error (message du compilateur) / contenu

5. **Toggle éditeur/preview dans `EditorScreen.kt`** :
   - ViewModel preview : recompile debounce ~500 ms sur changement de texte, scope dédié, cancel avant re-run
   - UI : bouton/icône dans la top bar ou tabs SlidingPane — bascule éditeur ↔ preview
   - Ne casser pas la coloration tree-sitter si déjà branchée (composants séparés).

## Validation
- `./gradlew :app:assembleDebug`
- Coller un petit `.qd` de test (voir `~/Documents/GitHub/Quarkdown/test.qd`) et vérifier que la preview charge sans crash (si émulateur dispo ; sinon laisser le chemin loggable).

## Risques / notes
- R8 : garder debug non-shrinké ; si build release cassé, ne pas bloquer.
- Si l'API pipeline est floue, chercher dans les sources Quarkdown locales `~/Documents/GitHub/Quarkdown/` (même repo que les jars).
- Ne pas toucher `cpp/`, `treesitter/`, `highlight/`, `lsp/`.
