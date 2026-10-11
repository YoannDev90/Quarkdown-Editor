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

```bash
export ANDROID_HOME=$HOME/.local/share/mise/installs/android-sdk/23.0
export JAVA_HOME=$HOME/.local/share/mise/installs/java/21

./gradlew :app:assembleDebug
```

Le résultat est dans `app/build/outputs/apk/debug/`.

### Prérequis

- JDK 21
- Android SDK (platforms 35/37, build-tools, NDK 27)
- Jars Quarkdown dans `app/libs/` : copier depuis `/opt/quarkdown/lib/` (voir `plan.md` pour la liste)

## Structure du projet

```
app/src/main/
├─ cpp/                    # grammars tree-sitter + JNI (libquarkdown-ts.so)
├─ assets/
│  ├─ queries/             # highlights.scm (block + inline)
│  ├─ html-lib/            # katex, highlight.js… pour la preview
│  └─ qd-docs/             # catalogue stdlib pour le LSP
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

## Licence

GPL-3.0 — voir [LICENSE](LICENSE). Imposée par la licence de Quarkdown.
