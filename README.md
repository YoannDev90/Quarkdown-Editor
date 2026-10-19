# Quarkdown Android

A **Quarkdown** / Markdown editor for Android, in Kotlin + Jetpack Compose.

> Personal project. Not published on the Play Store. Licensed under **GPL-3.0** (imposed by Quarkdown).

## Features

| | Status |
|---|---|
| Text editor (`.qd` / `.md`) | ✅ |
| Syntax highlighting (tree-sitter) | ✅ |
| Embedded LSP (completions / hover / diagnostics) | ✅ |
| HTML preview (in-process compilation) | ✅ |
| Open / save via SAF (Storage Access Framework) | ✅ |
| Recent documents | ✅ |
| Settings (font size, preview debounce, Material You) | ✅ |

## Architecture

Quarkdown is written in Kotlin/JVM, so the compiler and LSP are **embedded in-process** in the app (no server process, no stdio/JSON-RPC).

- **Highlighting**: native tree-sitter bindings (`ktreesitter-android`) + Quarkdown grammars compiled to `.so` via NDK/CMake, with `highlights.scm` queries (block + inline with injections).
- **Compilation**: Quarkdown included as a source build (`includeBuild` of the `quarkdown-src` submodule), pipeline `PipelineExecutionStrategy` → HTML + assets (KaTeX, highlight.js…) rendered in a `WebView`.
- **LSP**: `QuarkdownLanguageServer` instantiated directly, custom Kotlin `LanguageClient` (no JSON-RPC), stdlib function catalog bundled in the build-generated `qd-docs` assets and extracted on first launch.

## Tech stack

- Kotlin 2.4.20, AGP 9.3.1 (integrated Kotlin), Compose BOM 2026.09.00
- minSdk 26, compileSdk 37, NDK 27, Gradle 9.5.1
- `ktreesitter-android` 0.25.1 (grammar ABI 14)
- DataStore Preferences (settings + recent documents)

## Build

Prerequisites (managed by `mise` where possible):

- **mise**: `mise install` sets up JDK 21, Node 22, ktlint, pre-commit.
- **Android SDK** (`ANDROID_HOME`): platforms 35/37, build-tools, NDK 27.
- **Git submodules**: `mise run submodules` (quarkdown, tree-sitter grammars, android-tools).

```bash
mise install && mise run submodules
export ANDROID_HOME=$HOME/.local/share/mise/installs/android-sdk/23.0

./gradlew :app:assembleDebug
# or: mise run debug
```

The APK lands in `app/build/outputs/apk/debug/`.

Node/npm is required by the build: it powers the HTML runtime bundle
(`:quarkdown-html:bundleThirdParty` — esbuild, sass, third-party lib copies).

### External sources (submodules)

Nothing is vendored: source dependencies live in git submodules and the
build assembles the artifacts on the fly.

| Submodule | Role |
|---|---|
| `quarkdown-src` | Quarkdown compiler (includeBuild), pinned on iamgio/quarkdown#737 |
| `app/src/main/cpp/grammars/tree-sitter-quarkdown` | Tree-sitter block + inline grammars (kinten108101) |
| `app/src/main/cpp/third_party/tree-sitter` | Tree-sitter runtime (v0.27.1) |
| `tools` | Shared dev tools (YoannDev90/android-tools) |

Three things are generated at build time into `app/build/generated/assets/`
(exposed as an assets source directory, never committed):

- `queries/`: `highlights.scm` queries copied from the tree-sitter submodule.
- `html-runtime/`: compiled HTML runtime from `quarkdown-html` (themes, KaTeX,
  mermaid, highlight.js…), copied by the `:app:syncHtmlRuntime` task.
- `qd-docs/`: Dokka stdlib documentation catalog (LSP completions/hover), copied
  from `:quarkdocGenerate` by the `:app:syncQdDocs` task.

## Project structure

```
app/src/main/
├─ cpp/                    # tree-sitter grammars + runtime (submodules) + JNI
├─ assets/                 # demo files… (qd-docs, html-runtime, queries are build-generated)
└─ java/com/quarkdown/android/
   ├─ ui/editor/           # Compose screens (editor, preview, settings)
   ├─ highlight/           # tree-sitter highlighting → AnnotatedString
   ├─ treesitter/          # native JNI bindings
   ├─ compiler/            # in-process Quarkdown pipeline
   ├─ preview/             # WebView
   ├─ lsp/                 # embedded LSP
   └─ util/                # settings, UTF-16/byte conversions…
```

## Notes & limitations

- Two Quarkdown classes reference `java.awt` (fonts/colors) → `NoClassDefFoundError` if used; wrapped in try/catch with graceful degradation.
- Mermaid / node / network features are degraded on Android (no node runtime).
- APK size ~30–40 MB (jars + embedded assets).

## Acknowledgements

Thanks to the open source projects whose code or work makes this possible:

| Project | Usage |
|---|---|
| [iamgio/quarkdown](https://github.com/iamgio/quarkdown) | Embedded Quarkdown compiler (GPL-3.0, imposed license) |
| [kinten108101/tree-sitter-quarkdown](https://github.com/kinten108101/tree-sitter-quarkdown) | Tree-sitter block + inline grammars, highlight queries |
| [tree-sitter/tree-sitter](https://github.com/tree-sitter/tree-sitter) | Tree-sitter runtime (C parser, API) |
| [tree-sitter/kotlin-tree-sitter](https://github.com/tree-sitter/kotlin-tree-sitter) | Kotlin/Android bindings (`ktreesitter-android`) |
| [QuentinWidlocher/zed-quarkdown](https://github.com/QuentinWidlocher/zed-quarkdown) | Highlight queries adapted for Compose |
| [MDeiml/tree-sitter-markdown](https://github.com/MDeiml/tree-sitter-markdown) | Original query captures (via Helix) |
| [helix-editor/helix](https://github.com/helix-editor/helix) | Original `@markup.*` captures |

## License

GPL-3.0 — see [LICENSE](LICENSE). Imposed by Quarkdown's license.
