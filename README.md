# Quarkdown Editor

A **Quarkdown** / **Markdown** editor for Android,
built in Kotlin & Jetpack Compose.

## Features

| Feature | Status |
|---------|---|
| Text editor (`.qd` / `.md`) | ✅ |
| Syntax highlighting (tree-sitter) | ✅ |
| Embedded LSP (completions / hover / diagnostics) | ✅ |
| HTML preview (in-process compilation) | ✅ |
| Open / save via SAF (Storage Access Framework) | ✅ |
| Recent documents | ✅ |
| Settings (font size, preview debounce, Material You) | ✅ |
| Custom fonts (import `.ttf` / `.otf`) | ✅ |
| Tabs, save / find / replace shortcuts, go-to-line, word count | ✅ |
| Session restore (open tabs, drafts, cursor) | ✅ |
| File tree: create, rename, delete | ✅ |
| Preview: heading table of contents, zoom, HTML share, PDF export, print | ✅ |
| Bracket-pair highlighting | ✅ |
| French / English UI (Android string resources) | ✅ |
| Code folding (heading sections, fenced code blocks) | ✅ |

## Architecture

Quarkdown is written in Kotlin/JVM,
so the compiler and LSP are **embedded in-process** in the app
(no server process, no stdio/JSON-RPC).

- **Highlighting**: native tree-sitter bindings
(`ktreesitter-android`) + Quarkdown grammars compiled to `.so`
via NDK/CMake,with `highlights.scm` queries
(block + inline with injections).

- **Compilation**: Quarkdown included as a source build
(`includeBuild` of the `quarkdown-src` submodule), pipeline
`PipelineExecutionStrategy` → HTML + assets
(KaTeX, highlight.js…) rendered in a `WebView`.

- **LSP**: `QuarkdownLanguageServer` instantiated directly,
custom Kotlin `LanguageClient` (no JSON-RPC),
stdlib function catalog bundled in the build-generated
`qd-docs` assets and extracted on first launch.

## Build

Prerequisites (managed by [`mise`](https://mise.jdx.dev/) where possible):

- **mise**: `mise install` sets up JDK 21, Node 22, Android SDK 23
  (`ANDROID_HOME`, `adb`… on PATH), ktlint, pre-commit — and installs the
  git hooks automatically.
- **Git submodules**: `mise run submodules` (quarkdown, tree-sitter grammars, android-tools).

```bash
mise install && mise run submodules

./gradlew :app:assembleDebug
# or: mise run debug-android
```

The APK lands in `app/build/outputs/apk/debug/`.

### Continuous integration

`.github/workflows/ci.yml` runs on every push to `main` and on every pull
request: ktlint, unit tests (`:app` and `:core`), Android lint and a debug
APK build. Third-party actions are pinned to a commit SHA and the job only
requests read access to the repository.

Node/npm is required by the build: it powers the HTML runtime bundle
(`:quarkdown-html:bundleThirdParty` — esbuild, sass, third-party lib copies).

### External sources (submodules)

Nothing is vendored: source dependencies live in git submodules and the
build assembles the artifacts on the fly.

Three things are generated at build time into `app/build/generated/assets/`
(exposed as an assets source directory, never committed):

- `queries/`: `highlights.scm` queries copied from the tree-sitter submodule.
- `html-runtime/`: compiled HTML runtime from `quarkdown-html` (themes, KaTeX,
  mermaid, highlight.js…), copied by the `:app:syncHtmlRuntime` task.
- `qd-docs/`: Dokka stdlib documentation catalog (LSP completions/hover), copied
  from `:quarkdocGenerate` by the `:app:syncQdDocs` task.

## Project structure

```tree
core/src/commonMain/kotlin/dev/quarkdown/editor/
├─ editor/                 # logique pure : recherche, undo/redo, auto-indent, raccourcis
├─ document/               # onglets, bus d'intentions, EditorConfig, références de fichier
├─ diff/ files/ settings/  # diff de lignes, arbre de fichiers, réglages
├─ font/                   # lecture de la table `name` des polices
└─ platform/               # contrats : DocumentStore, SettingsStore, AssetLoader, RuntimeInstaller, Logger

app/src/main/
├─ cpp/                    # tree-sitter grammars + runtime (submodules) + JNI
├─ assets/                 # demo files… (qd-docs, html-runtime, queries are build-generated)
└─ kotlin/dev/quarkdown/editor/android/
   ├─ ui/editor/           # Compose screens (editor, preview, settings)
   ├─ highlight/           # tree-sitter highlighting → AnnotatedString
   ├─ treesitter/          # native JNI bindings
   ├─ compiler/            # in-process Quarkdown pipeline
   ├─ preview/             # WebView
   ├─ lsp/                 # embedded LSP
   └─ util/                # réglages, UTF-16/byte conversions…
```

## Notes & limitations

- Two Quarkdown classes reference `java.awt` (fonts/colors) → `NoClassDefFoundError` if used; wrapped in try/catch with graceful degradation.
- Mermaid / node / network features are degraded on Android (no node runtime).
- APK size ~30–40 MB (jars + embedded assets).
- Code folding is implemented as a visual transformation: folded ranges are
  replaced by a `⋯` marker and the caret/offset mapping stays on the source
  text. Folding is disabled while searching or jumping to a line, and a fold
  reopens as soon as the caret enters its range.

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
