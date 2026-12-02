package dev.quarkdown.editor.android.ui.editor.core

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.quarkdown.editor.android.R
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** Largeur de la colonne de minimap (plan 8 §1 : ~40-48dp). */
val MINIMAP_WIDTH = 44.dp

/**
 * Seuils d'affichage de la minimap, mesurés sur le volet éditeur :
 *  - largeur ≥ [MINIMAP_MIN_WIDTH] : de la place pour la gouttière, une colonne
 *    de texte exploitable et les 44dp de minimap ;
 *  - hauteur ≥ [MINIMAP_MIN_HEIGHT] : en dessous, le volet est trop court pour
 *    qu'un réticule ait du sens.
 *
 * Le mode split paysage (volet éditeur ≈ 457×350dp) tombe sous la seconde
 * borne → minimap masquée, comme voulu (« hidden en mode split où la largeur
 * manque ») ; le plein écran paysage court aussi (≈ 350dp de haut).
 */
val MINIMAP_MIN_WIDTH = 360.dp

/** Voir [MINIMAP_MIN_WIDTH]. */
val MINIMAP_MIN_HEIGHT = 560.dp

/** Hauteur maximale d'un trait de ligne (~2px, plan 8 §1). */
private val TICK_HEIGHT = 2.dp

/** Marge horizontale des traits dans la colonne. */
private val TICK_INSET = 5.dp

/** Nombre maximal de lignes échantillonnées. */
private const val MAX_TICKS = 500

/** Écart minimal (px) entre deux traits dessinés : évite la bouillie quand le document est long. */
private const val MIN_TICK_GAP_PX = 2f

/** Seuil identique à `QuarkdownHighlighter.MAX_LENGTH` : au-delà, texte nu. */
private const val MAX_HIGHLIGHTED_LENGTH = 50_000

/** Largeur relative minimale d'un trait (une ligne courte reste visible). */
private const val MIN_BAR_FRACTION = 0.06f

/** Longueur de ligne (caractères) donnant la largeur maximale d'un trait. */
private const val BAR_FULL_WIDTH_CHARS = 80f

/** Trait de ligne échantillonné : position verticale (repère champ) + largeur + couleur. */
private data class MinimapTick(
    val top: Float,
    val widthFraction: Float,
    val color: Color,
)

/**
 * Minimap de l'éditeur : colonne à droite du champ, en **affichage seul**.
 *
 * - un trait horizontal par ligne non vide, largeur proportionnelle au contenu
 *   de la ligne (comme une mini-carte de code) et coloré par famille syntaxique
 *   issue du highlighter existant — les styles sont lus dans
 *   `layoutResult.layoutInput` (le texte transformé déjà produit pour le champ :
 *   aucune coloration supplémentaire par frappe) ;
 * - réticule translucide sur la fenêtre visible (position du scroll / hauteur
 *   du contenu) ;
 * - tap **ou** drag vertical → défilement du conteneur de l'éditeur vers la
 *   ligne visée, via l'ancrage champ↔racine déjà utilisé par le
 *   scroll-to-definition LSP (`localPositionOf`).
 *
 * La liste des traits est mémorisée sur [layoutResult] : elle ne dépend pas du
 * scroll (positions dans le repère du champ), seuls le réticule et l'ancrage
 * sont relus à chaque dessin. Rendu seul, jamais d'édition.
 */
@Composable
fun EditorMinimap(
    layoutResult: TextLayoutResult?,
    scrollState: ScrollState,
    fieldCoordinates: LayoutCoordinates?,
    rootCoordinates: LayoutCoordinates?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val defaultTickColor = colors.onSurfaceVariant.copy(alpha = 0.45f)
    val background = colors.surfaceVariant.copy(alpha = 0.35f)
    val separator = colors.outlineVariant.copy(alpha = 0.50f)
    val viewportFill = colors.onSurface.copy(alpha = 0.10f)
    val viewportStroke = colors.onSurface.copy(alpha = 0.35f)
    val density = LocalDensity.current
    val tickHeightPx = with(density) { TICK_HEIGHT.toPx() }
    val tickInsetPx = with(density) { TICK_INSET.toPx() }
    val separatorPx = with(density) { 1.dp.toPx() }
    val minimapDescription = stringResource(R.string.editor_minimap_desc)

    val ticks =
        remember(layoutResult, defaultTickColor) {
            minimapTicks(layoutResult, defaultTickColor)
        }
    val lineHeightPx =
        remember(layoutResult) {
            layoutResult?.let { result ->
                if (result.lineCount > 0) result.getLineBottom(0) - result.getLineTop(0) else 0f
            } ?: 0f
        }
    val scope = rememberCoroutineScope()

    Canvas(
        modifier =
            modifier
                .width(MINIMAP_WIDTH)
                .fillMaxHeight()
                .semantics {
                    contentDescription = minimapDescription
                }.pointerInput(layoutResult) {
                    // Tap et drag dans un seul détecteur : deux `pointerInput`
                    // séparés se disputent la consommation du geste et le drag
                    // s'interrompt au moindre appui.
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var dragged = false
                        var lastY = down.position.y
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            lastY = change.position.y
                            if (!dragged && abs(lastY - down.position.y) > viewConfiguration.touchSlop) {
                                dragged = true
                            }
                            if (dragged) {
                                change.consume()
                                val target = minimapScrollTarget(lastY, size.height.toFloat(), scrollState)
                                if (target != scrollState.value) scope.launch { scrollState.scrollTo(target) }
                            }
                        }
                        if (!dragged) {
                            val target = minimapScrollTarget(lastY, size.height.toFloat(), scrollState)
                            scope.launch { scrollState.animateScrollTo(target) }
                        }
                    }
                },
    ) {
        drawRect(color = background)
        drawLine(
            color = separator,
            start = Offset(0f, 0f),
            end = Offset(0f, size.height),
            strokeWidth = separatorPx,
        )

        val field = fieldCoordinates?.takeIf { it.isAttached }
        val root = rootCoordinates?.takeIf { it.isAttached }
        if (field == null || root == null || ticks.isEmpty()) return@Canvas
        val contentHeight = (scrollState.maxValue + scrollState.viewportSize).toFloat()
        if (contentHeight <= 0f) return@Canvas

        // Repère commun : toute la hauteur de contenu (champ + marges) ramenée
        // à la hauteur de la colonne — traits et réticule restent donc cohérents.
        val scrollPx = scrollState.value.toFloat()
        val scale = size.height / contentHeight
        val fieldTop =
            runCatching { field.localPositionOf(root, Offset.Zero).y }.getOrNull()
                ?: return@Canvas
        val contentTop = fieldTop + scrollPx
        val tickWidth = (size.width - 2 * tickInsetPx).coerceAtLeast(1f)
        // Hauteur du trait = pas de ligne dans la minimap, plafonnée à 2dp :
        // au-delà, les traits se chevauchent et forment un bloc plein.
        val barHeight =
            if (lineHeightPx > 0f) {
                (scale * lineHeightPx * 0.8f).coerceIn(1f, tickHeightPx)
            } else {
                tickHeightPx
            }
        val step = max(1, ceil(ticks.size * MIN_TICK_GAP_PX / size.height).toInt())

        var index = 0
        while (index < ticks.size) {
            val tick = ticks[index]
            val top = (contentTop + tick.top) * scale
            if (top >= -barHeight && top <= size.height) {
                drawRect(
                    color = tick.color,
                    topLeft = Offset(x = tickInsetPx, y = top),
                    size = Size(width = (tickWidth * tick.widthFraction).coerceAtLeast(1f), height = barHeight),
                )
            }
            index += step
        }

        val viewportTop = scrollPx * scale
        val viewportHeight = (scrollState.viewportSize.toFloat() * scale).coerceAtLeast(2f)
        drawRect(
            color = viewportFill,
            topLeft = Offset(0f, viewportTop),
            size = Size(width = size.width, height = viewportHeight),
        )
        drawRect(
            color = viewportStroke,
            topLeft = Offset(separatorPx, viewportTop + separatorPx),
            size =
                Size(
                    width = (size.width - 2 * separatorPx).coerceAtLeast(1f),
                    height = (viewportHeight - 2 * separatorPx).coerceAtLeast(1f),
                ),
            style = Stroke(width = separatorPx),
        )
    }
}

/**
 * Couleur et largeur par ligne échantillonnée, tirées des styles du texte déjà
 * mis en page.
 *
 * Les lignes vides sont ignorées : leur trait pleine largeur transformait la
 * minimap en barre uniforme dès qu'un document séparait ses paragraphes.
 *
 * Passages bornés : les styles n'existent que si le highlighter a travaillé
 * (texte ≤ [MAX_HIGHLIGHTED_LENGTH] caractères), donc le tableau de couleurs
 * reste ≤ ~50 000 entrées. Les styles sans couleur explicite (gras, fond de
 * recherche/diagnostic) sont ignorés et laissent la couleur par défaut.
 */
private fun minimapTicks(
    layoutResult: TextLayoutResult?,
    defaultColor: Color,
): List<MinimapTick> {
    val result = layoutResult ?: return emptyList()
    val total = result.lineCount
    if (total <= 0) return emptyList()

    val styled = result.layoutInput.text
    val lineColors: Array<Color?>? =
        if (styled.spanStyles.isEmpty() || styled.length > MAX_HIGHLIGHTED_LENGTH) {
            null
        } else {
            arrayOfNulls(total)
        }
    if (lineColors != null) {
        for (range in styled.spanStyles) {
            val color = range.item.color
            if (color == Color.Unspecified) continue
            val startLine = runCatching { result.getLineForOffset(range.start) }.getOrNull() ?: continue
            val end =
                runCatching { result.getLineForOffset((range.end - 1).coerceAtLeast(range.start)) }
                    .getOrNull() ?: continue
            for (line in startLine..end) {
                if (line in 0 until total) lineColors[line] = color
            }
        }
    }

    val lines =
        (0 until total).map { line ->
            val start = runCatching { result.getLineStart(line) }.getOrNull() ?: 0
            val end = runCatching { result.getLineEnd(line, visibleEnd = false) }.getOrNull() ?: start
            styled.text.substring(start.coerceIn(0, styled.length), end.coerceIn(start, styled.length))
        }
    return minimapBars(lines).map { bar ->
        MinimapTick(
            top = result.getLineTop(bar.line),
            widthFraction = bar.widthFraction,
            color = lineColors?.get(bar.line) ?: defaultColor,
        )
    }
}

/** Trait à dessiner : index de la ligne source + largeur relative (0..1). */
internal data class MinimapBar(
    val line: Int,
    val widthFraction: Float,
)

/**
 * Traits de la minimap, calculés sur le texte ligne par ligne :
 * - les lignes vides (ou blanches) sont ignorées — leur trait pleine largeur
 *   transformait la minimap en barre uniforme dès qu'un document séparait ses
 *   paragraphes ;
 * - la largeur suit la longueur de la ligne, plafonnée à
 *   [BAR_FULL_WIDTH_CHARS] caractères et plancher [MIN_BAR_FRACTION] ;
 * - au-delà de [MAX_TICKS] lignes, un échantillonnage régulier garde la carte
 *   lisible sans parcourir tout le document à chaque dessin.
 */
internal fun minimapBars(
    lines: List<String>,
    maxBars: Int = MAX_TICKS,
): List<MinimapBar> {
    if (lines.isEmpty()) return emptyList()
    val stride = max(1, lines.size / maxBars)
    val bars = ArrayList<MinimapBar>((lines.size + stride - 1) / stride)
    var line = 0
    while (line < lines.size) {
        val content = lines[line].trim()
        if (content.isNotEmpty()) {
            bars.add(
                MinimapBar(
                    line = line,
                    widthFraction =
                        (content.length / BAR_FULL_WIDTH_CHARS).coerceIn(MIN_BAR_FRACTION, 1f),
                ),
            )
        }
        line += stride
    }
    return bars
}

/**
 * Cible de scroll pour un appui à la hauteur [minimapY] de la minimap
 * (hauteur [minimapHeightPx]) : la position visée est centrée dans le viewport,
 * ce qui rend le drag stable (le centre du réticule ramène au même endroit).
 */
private fun minimapScrollTarget(
    minimapY: Float,
    minimapHeightPx: Float,
    scrollState: ScrollState,
): Int {
    if (minimapHeightPx <= 0f) return scrollState.value
    val contentHeight = (scrollState.maxValue + scrollState.viewportSize).toFloat()
    val contentY = minimapY / minimapHeightPx * contentHeight
    val target = contentY - scrollState.viewportSize / 2f
    return target.roundToInt().coerceIn(0, scrollState.maxValue)
}
