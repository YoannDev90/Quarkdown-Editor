# Sous-plan 4 — LSP in-process (Phase 4)

> Prérequis : sous-plan 1. Indépendant des sous-plans 2 et 3 (aucun partage de fichiers).
> Objectif : LSP Quarkdown embarqué : completions, hover, diagnostics dans l'éditeur.

## Travaux

1. **Bundler docs stdlib** : copier `/opt/quarkdown/docs/quarkdown-stdlib/` (~3.8 Mo, 202 pages HTML) → `app/src/main/assets/qd-docs/` (structuré pour qu'à l'extraction on obtienne `filesDir/quarkdown-install/docs/...`).
   - Extraction 1er lancement (ou lazy) vers `filesDir/quarkdown-install/` avec fichier `.extracted` marker ; utilitaire `DocInstaller.kt` ou `LspAssets.kt`.

2. **`app/src/main/java/com/quarkdown/android/lsp/QdLanguageService.kt`** :
   - Instancier `QuarkdownLanguageServer(File(filesDir, "quarkdown-install"), executor, onExit)` (classe `com.quarkdown.lsp.QuarkdownLanguageServer` — vérifier le package exact dans le jar)
   - Implémenter un `AndroidLanguageClient : LanguageClient` (LSP4J) :
     - `publishDiagnostics` → StateFlow/SharedFlow vers l'UI
     - `logMessage`/`showMessage` → Logcat + event UI
   - Appels directs (pas de stdio/JSON-RPC) :
     - `server.initialized` / `textDocumentService.didOpen/didChange` (Full sync) sur frappe avec debounce ~300 ms
     - `completion(document, position)` → `List<CompletionItem>`
     - `hover(document, position)` → `Hover`
   - Position LSP = UTF-16 line/character (aligné naturellement avec Compose/Java String)

3. **UI Compose dans l'éditeur** (nouveau fichier `ui/editor/LspOverlays.kt` ou `lsp/ui/` pour limiter les conflits) :
   - **Completions** : popup/sheet sous le curseur quand la réponse arrive ; liste des `CompletionItem` (label + detail/documentation), insertion du `insertText`/textEdit au tap ; déclencheur naturel via le LSP (pas de logique de trigger maison sauf refresh sur `.`, `[`, `:`)
   - **Hover** : long-press ou tooltip au survol position curseur ; affiche `Hover.contents` (markdown/plaintext)
   - **Diagnostics** : sous-scoret/wavy underline coloré par severity (error=red, warning=orange, info=blue) — via VisualTransformation dédiée ou overlay de décoration, **sans casser** la coloration tree-sitter si déjà présente (composer les transformations ou utiliser un `VisualTransformation` combiné si les deux existent — sinon prioriser et noter)
   - Intégration minimale dans `EditorScreen.kt` : brancher le ViewModel LSP + overlays (marqué `// EXTENSION LSP` si le squelette phase 1 a laissé un slot)

4. **`EditorViewModel` ou `LspViewModel`** : orchestrer ouverture document, debounced didChange, réponses completion/hover, diagnostics state.

## Validation
- `./gradlew :app:assembleDebug`
- Note de test manuel : taper `.`, `[`, `:` pour déclencher completions ; vérifier diagnostics sur syntaxe invalide.
- Si conflit de position UTF-16, tester avec accents/emoji.

## Anti-conflit
- Ne pas toucher `cpp/`, `highlight/` (sauf combinaison de transformations si indispensable, sinon laisser un TODO), `compiler/`, `preview/`, `app/libs/`.
- EditorScreen : uniquement couches LSP (popup + overlay diagnostics + hover).
- `build.gradle.kts` : inchangé (LSP4J/Gson déjà dans les jars quarkdown copiés par le sous-plan 3 — **attention** : si les jars ne sont pas encore copiés, le sous-plan 4 peut ne pas compiler ; dans ce cas soit dépendre de la copie des jars, soit noter que `lsp4j` peut être ajouté comme dep Maven temporaire `org.eclipse.lsp4j:org.eclipse.lsp4j` + gson. Préférer s'appuyer sur les jars du sous-plan 3 ; si bloqué, ajouter les deps Maven et le signaler).
