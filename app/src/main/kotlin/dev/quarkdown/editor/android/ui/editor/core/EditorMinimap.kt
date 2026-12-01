package dev.quarkdown.editor.android.ui.editor.core

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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

/** Hauteur d'un trait de ligne (~2px, plan 8 §1). */
private val TICK_HEIGHT = 2.dp

/** Marge horizontale des traits dans la colonne. */
private val TICK_INSET = 5.dp

/** Nombre maximal d'échantillons dessinés (stride = max(1, total / 500)). */
private const val MAX_TICKS = 500

/** Seuil identique à `QuarkdownHighlighter.MAX_LENGTH` : au-delà, texte nu. */
private const val MAX_HIGHLIGHTED_LENGTH = 50_000

/** Trait de ligne échantillonné : position verticale (repère champ) + couleur. */
private data class MinimapTick(
    val top: Float,
    val color: Color,
)

/**
 * Minimap de l'éditeur : colonne à droite du champ, en **affichage seul**.
 *
 * - traits d'environ [TICK_HEIGHT] par ligne logique échantillonnée
 *   (stride `max(1, total / 500)`), colorés par famille syntaxique issue du
 *   highlighter existant — les styles sont lus dans `layoutResult.layoutInput`
 *   (le texte transformé déjà produit pour le champ : aucune coloration
 *   supplémentaire par frappe) ;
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
    val scope = rememberCoroutineScope()

    Canvas(
        modifier =
            modifier
                .width(MINIMAP_WIDTH)
                .fillMaxHeight()
                .semantics {
                    contentDescription = minimapDescription
                }.pointerInput(layoutResult) {
                    detectTapGestures { offset ->
                        val target =
                            minimapScrollTarget(offset.y, size.height.toFloat(), scrollState)
                        scope.launch { scrollState.animateScrollTo(target) }
                    }
                }.pointerInput(layoutResult) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val target =
                            minimapScrollTarget(
                                change.position.y,
                                size.height.toFloat(),
                                scrollState,
                            )
                        scope.launch { scrollState.scrollTo(target) }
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

        val field = fieldCoordinates
        val root = rootCoordinates
        if (field == null || root == null || ticks.isEmpty()) return@Canvas
        val contentHeight = (scrollState.maxValue + scrollState.viewportSize).toFloat()
        if (contentHeight <= 0f) return@Canvas

        // Repère commun : toute la hauteur de contenu (champ + marges) ramenée
        // à la hauteur de la colonne — traits et réticule restent donc cohérents.
        val scrollPx = scrollState.value.toFloat()
        val scale = size.height / contentHeight
        val fieldTop = field.localPositionOf(root, Offset.Zero).y + scrollPx
        val tickWidth = (size.width - 2 * tickInsetPx).coerceAtLeast(1f)

        for (tick in ticks) {
            val top = (fieldTop + tick.top) * scale
            if (top < -tickHeightPx || top > size.height) continue
            drawRect(
                color = tick.color,
                topLeft = Offset(x = tickInsetPx, y = top),
                size = Size(width = tickWidth, height = tickHeightPx),
            )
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
 * Couleur par ligne échantillonnée, tirée des styles du texte déjà mis en page.
 *
 * Passages bornés : les styles ne existent que si le highlighter a travaillé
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

    val stride = maxOf(1, total / MAX_TICKS)
    val ticks = ArrayList<MinimapTick>((total + stride - 1) / stride)
    var line = 0
    while (line < total) {
        ticks.add(MinimapTick(result.getLineTop(line), lineColors?.get(line) ?: defaultColor))
        line += stride
    }
    return ticks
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
