# Sous-plan 2 — Tree-sitter (Phase 2)

> Prérequis : sous-plan 1 (squelette + stub CMake éventuel à remplacer).
> Objectif : coloration syntaxique Quarkdown dans l'éditeur via ktreesitter-android.

## Travaux

1. **Copier grammaires** (sources locales, rev 3633ab4) :
   - `cp -r ~/Documents/GitHub/zed-quarkdown/grammars/quarkdown/tree-sitter-quarkdown/src/* app/src/main/cpp/grammars/block/`
   - `cp -r ~/Documents/GitHub/zed-quarkdown/grammars/quarkdown/tree-sitter-quarkdown-inline/src/* app/src/main/cpp/grammars/inline/`
   - Vérifier la présence de `parser.c`, `scanner.c`, `tree_sitter/*.h`.

2. **`app/src/main/cpp/CMakeLists.txt`** (remplace le stub phase 1) :
   - `cmake_minimum_required`, `project(quarkdown-ts)`
   - `add_library(quarkdown-ts SHARED quarkdown_ts_jni.c grammars/block/src/parser.c grammars/block/src/scanner.c grammars/inline/src/parser.c grammars/inline/src/scanner.c)`
   - include dirs : `grammars/block/src`, `grammars/inline/src`
   - `find_library(log-lib log)` + `target_link_libraries(quarkdown-ts ${log-lib})`
   - Supprimer le `empty.c` placeholder s'il existe.

3. **`app/src/main/cpp/quarkdown_ts_jni.c`** :
   - `#include <jni.h>`, `#include "tree_sitter/api.h"`
   - `const TSLanguage *tree_sitter_quarkdown(void);`
   - `const TSLanguage *tree_sitter_quarkdown_inline(void);`
   - JNI : `JNIEXPORT jlong JNICALL Java_com_quarkdown_android_treesitter_Native_quarkdownLanguage(...)` → cast du pointur en jlong
   - idem `..._quarkdownInlineLanguage`
   - (vérifier les noms exacts des fonctions dans les parser.c compilés : symboles `tree_sitter_quarkdown` et `tree_sitter_quarkdown_inline`)

4. **`app/src/main/java/com/quarkdown/android/treesitter/Native.kt`** :
   ```kotlin
   object Native {
     init { System.loadLibrary("quarkdown-ts") }
     external fun quarkdownLanguage(): Long
     external fun quarkdownInlineLanguage(): Long
   }
   ```

5. **Assets queries** : adapter `highlights.scm` (block) et `highlights_inline.scm` depuis zed-quarkdown → `app/src/main/assets/queries/`. Mapper les captures helix/zed (`@markup.heading`, `@markup.raw.block`, `@punctuation.special`, captures qcmd : `qcmd_marker`, `qcmd_name`, `qcmd_param_key`…) vers une palette stable (noms de captures conservés dans le fichier scm ; le Kotlin fera le mapping).

6. **`app/src/main/java/com/quarkdown/android/highlight/QuarkdownHighlighter.kt`** :
   - 2 `Parser` (Language(Native.quarkdownLanguage()), Language(Native.quarkdownInlineLanguage()))
   - 2 `Query` chargés depuis assets
   - fonction `highlight(text: String): AnnotatedString` (ou VisualTransformation) :
     - parse block, pour chaque nœud `(inline)` (et `pipe_table_cell`) extraire le sous-texte → parse inline avec offset
     - exécuter queries, capture → SpanStyle via mapping couleurs Material `ColorScheme` (headings, code, emphasis, links, qcmd…)
   - conversions UTF-16 Compose ↔ byte UTF-8 tree-sitter via `Point` / byte ranges (test accents/emoji)
   - reparse incrémental si possible (`Parser.parse(text, oldTree)`)

7. **`QuarkdownVisualTransformation.kt`** (ou dans highlight/) : implémente `VisualTransformation` (offset mapping 1:1 si on produit un AnnotatedString de même longueur — objectif : garder longueur identique pour éviter les décalages de cursor).

8. **Branchement** : dans `EditorScreen.kt`, utiliser la transformation (remplacer le `visualTransformation` default ou le paramètre laissé en extension). Ne toucher qu'à ce point.

## Validation
- `./gradlew :app:assembleDebug` passe (NDK 27 disponible).
- Si un émulateur est dispo : test optionnel, sinon laisser une note "test manuel sur test.qd".

## Anti-conflit
- Ne pas toucher à `app/libs/`, `compiler/`, `lsp/`, `preview/`.
- EditorScreen : uniquement la ligne/couche visualTransformation.
- Ne pas modifier `app/build.gradle.kts` sauf si une dep Kotlin/NDK manque (auquel cas, commenter dans le rapport).
