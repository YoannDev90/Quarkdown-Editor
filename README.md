# Quarkdown Android

Éditeur **Quarkdown** / Markdown pour Android, en Kotlin + Jetpack Compose.

> Projet perso. Non publié sur Play Store / F Licence **GPL-3.0** (imposée par Quarkdown).

## Fonctionnalités

| | État |
|---|---|
| Éditeur texte (`.qd` / `.md`) | ✅ |
| Coloration syntaxique (tree-sitter) | ✅ |
| LSP embarqué (completions / hover / diagnostics) | ✅ |
| Preview HTML (compilation in-process) | ✅ |
| Ouvrir / enregistrer via SAF (Storage Access Framework) | ✅ |
| Documents récents | ✅ |
| Réglages (taille police, debounce preview, Material You) | ✅ |

## Architecture

Quarkdown est écrit en Kotlin/JVM → le compilateur et le LSP sont **embarqués in-process** dans l'app (pas de processus serveur, pas de stdio/JSON-RPC).

- **Coloration** : bindings natifs tree-sitter (`ktreesitter-android`) + grammaires Quarkdown compilées en `.so` via NDK/CMake, requêtes `highlights.scm` (block + inline avec injections).
- **Compilation** : jars Quarkdown 2.5.1 copiés dans `app/libs/` (pas sur Maven Central), pipeline `PipelineExecutionStrategy` → HTML + assets (KaTeX, highlight.js…) rendus dans une `WebView`.
- **LSP** : `QuarkdownLanguageServer` instancié directement, `LanguageClient` Kotlin custom (pas de JSON-RPC), catalogue de fonctions stdlib bundlé dans `assets/qd-docs/` et extrait au 1er lancement.

## Stack technique

- Kotlin 2.4.20, AGP 9.3.1 (Kotlin intégré), Compose BOM 2026.09.00
- minSdk 26, compileSdk 37, NDK 27, Gradle 9.5.1
- `ktreesitter-android` 0.25.1 (ABI grammaire 14)
- DataStore Preferences (réglages + documents récents)

## Build

Prérequis (gérés par `mise` quand c'est possible) :

- **mise** : `mise install` installe JDK 21, Node 22, ktlint, pre-commit.
- **Android SDK** (`ANDROID_HOME`) : platforms 35/37, build-tools, NDK 27.
- **Submodules git** : `mise run submodules` (quarkdown, grammaires tree-sitter, android-tools).

```bash
mise install && mise run submodules
export ANDROID_HOME=$HOME/.local/share/mise/installs/android-sdk/23.0

./gradlew :app:assembleDebug
# ou : mise run debug
```

Le résultat est dans `app/build/outputs/apk/debug/`.

Node/npm est requis par le build : il sert au bundle du runtime HTML
(`:quarkdown-html:bundleThirdParty` — esbuild, sass, copie des libs tierces).

### Sources externes (submodules)

Rien de vendoré : les dépendances sources vivent dans des submodules et le
build assemble les artefacts à la volée.

| Submodule | Rôle |
|---|---|
| `quarkdown-src` | Compilateur Quarkdown (includeBuild), piné sur iamgio/quarkdown#737 |
| `app/src/main/cpp/grammars/tree-sitter-quarkdown` | Grammaires tree-sitter block + inline (kinten108101) |
| `app/src/main/cpp/third_party/tree-sitter` | Runtime tree-sitter (v0.27.1) |
| `tools` | Outils dev partagés (YoannDev90/android-tools) |

Au build, trois choses sont générées dans `app/build/generated/assets/`
(exposées comme source d'assets, jamais commitées) :

- `queries/` : requêtes `highlights.scm` copiées depuis le submodule tree-sitter.
- `html-runtime/` : runtime HTML compilé de `quarkdown-html` (thèmes, KaTeX,
  mermaid, highlight.js…), copié par la tâche `:app:syncHtmlRuntime`.
- `qd-docs/` : catalogue de doc stdlib Dokka (completions/hover LSP), copié
  depuis `:quarkdocGenerate` par la tâche `:app:syncQdDocs`.

## Structure du projet

```
app/src/main/
├─ cpp/                    # grammaires + runtime tree-sitter (submodules) + JNI
├─ assets/                 # demo… (qd-docs, html-runtime, queries générés au build)
└─ java/com/quarkdown/android/
   ├─ ui/editor/           # écrans Compose (éditeur, preview, réglages)
   ├─ highlight/           # coloration tree-sitter → AnnotatedString
   ├─ treesitter/          # bindings JNI natifs
   ├─ compiler/            # pipeline Quarkdown in-process
   ├─ preview/             # WebView
   ├─ lsp/                 # LSP embarqué
   └─ util/                # settings, conversions UTF-16/byte…
```

## Notes & limitations

- Deux classes Quarkdown référencent `java.awt` (fonts/couleurs) → `NoClassDefFoundError` si utilisées ; wrapper try/catch + dégradation.
- Mermaid / node / réseau dégradés sur Android (pas de runtime node).
- Taille APK ~30–40 Mo (jars + assets embarqués).

## Remerciements

Merci aux projets open source dont le code ou le travail rend tout ceci possible :

| Projet | Usage |
|---|---|
| [iamgio/quarkdown](https://github.com/iamgio/quarkdown) | Compilateur Quarkdown embarqué (GPL-3.0, licence imposée) |
| [kinten108101/tree-sitter-quarkdown](https://github.com/kinten108101/tree-sitter-quarkdown) | Grammaires tree-sitter block + inline, requêtes highlights |
| [tree-sitter/tree-sitter](https://github.com/tree-sitter/tree-sitter) | Runtime tree-sitter (parser C, API) |
| [tree-sitter/kotlin-tree-sitter](https://github.com/tree-sitter/kotlin-tree-sitter) | Bindings Kotlin/Android (`ktreesitter-android`) |
| [QuentinWidlocher/zed-quarkdown](https://github.com/QuentinWidlocher/zed-quarkdown) | Requêtes de coloration adaptées pour Compose |
| [MDeiml/tree-sitter-markdown](https://github.com/MDeiml/tree-sitter-markdown) | Captures d'origine des requêtes (via Helix) |
| [helix-editor/helix](https://github.com/helix-editor/helix) | Captures `@markup.*` d'origine |

## Licence

GPL-3.0 — voir [LICENSE](LICENSE). Imposée par la licence de Quarkdown.
