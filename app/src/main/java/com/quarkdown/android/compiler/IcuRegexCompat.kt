package com.quarkdown.android.compiler

import android.util.Log
import com.quarkdown.core.lexer.regex.pattern.TokenRegexPattern
import java.lang.reflect.Field
import java.lang.reflect.Modifier

/**
 * Compatibilité ICU (java.util.regex sur Android) pour les lexer Quarkdown.
 *
 * OpenJDK accepte `}` non échappé comme littéral ; ICU le rejette
 * (`Syntax error in regexp pattern`). Les patterns Quarkdown contiennent
 * des `\{#...}` (custom id) où le `}` fermant n'est pas échappé.
 *
 * Correctifs :
 * 1. `PatternHelpers.class` dans le jar est patché au build (recipe concat).
 * 2. Ici, on échappe aussi les `}` restants dans les `TokenRegexPattern`
 *    des pattern factories (héritage compris), puis on vide `groupifyCache`.
 */
object IcuRegexCompat {

    private const val TAG = "IcuRegexCompat"

    @Volatile
    private var installed = false

    fun install() {
        if (installed) return
        synchronized(this) {
            if (installed) return
            val ok = runCatching { patch() }.getOrElse { e ->
                Log.e(TAG, "install failed", e)
                false
            }
            Log.i(TAG, "install ok=$ok")
            installed = true
        }
    }

    private fun patch(): Boolean {
        var patched = 0
        val factoryClass =
            Class.forName("com.quarkdown.core.flavor.quarkdown.QuarkdownLexerFactory")
        val instance = factoryClass.getDeclaredField("INSTANCE").get(null)
        for (name in listOf("blockPatterns", "inlinePatterns", "functionCallPatterns")) {
            val field = factoryClass.getDeclaredField(name)
            field.isAccessible = true
            val holder = field.get(instance) ?: continue
            patched += patchHolder(holder)
        }
        val baseClass =
            Class.forName("com.quarkdown.core.flavor.base.BaseMarkdownLexerFactory")
        val baseInstance = baseClass.getDeclaredField("INSTANCE").get(null)
        for (name in listOf("blockPatterns", "inlinePatterns")) {
            val field = baseClass.getDeclaredField(name)
            field.isAccessible = true
            val holder = field.get(baseInstance) ?: continue
            patched += patchHolder(holder)
        }
        clearGroupifyCache()
        Log.i(TAG, "patched $patched TokenRegexPattern")
        return true
    }

    private fun patchHolder(holder: Any): Int {
        var count = 0
        var cls: Class<*>? = holder.javaClass
        while (cls != null && cls != Any::class.java) {
            for (field in cls.declaredFields) {
                if (!kotlin.Lazy::class.java.isAssignableFrom(field.type)) continue
                field.isAccessible = true
                val value = runCatching { (field.get(holder) as? kotlin.Lazy<*>)?.value }
                    .getOrNull() ?: continue
                count += when (value) {
                    is TokenRegexPattern -> if (patchPattern(value)) 1 else 0
                    is List<*> -> value.filterIsInstance<TokenRegexPattern>()
                        .count { patchPattern(it) }
                    else -> 0
                }
            }
            cls = cls.superclass
        }
        return count
    }

    private fun patchPattern(pattern: TokenRegexPattern): Boolean {
        val field = pattern.javaClass.getDeclaredField("regex")
        field.isAccessible = true
        val original = field.get(pattern) as? String ?: return false
        val fixed = escapeBareClosingBraces(original)
        if (fixed == original) return false
        setInstanceField(pattern, field, fixed)
        return true
    }

    private fun setInstanceField(target: Any, field: Field, value: Any?) {
        try {
            field.set(target, value)
            return
        } catch (_: Exception) {
            // fall through
        }
        try {
            val modifiers = Field::class.java.getDeclaredField("modifiers")
            modifiers.isAccessible = true
            modifiers.setInt(field, field.modifiers and Modifier.FINAL.inv())
            field.set(target, value)
        } catch (e: Exception) {
            Log.e(TAG, "failed to set ${field.name} on ${target.javaClass.name}", e)
        }
    }

    private fun clearGroupifyCache() {
        val ktClass =
            Class.forName("com.quarkdown.core.lexer.regex.pattern.RegexPatternGroupKt")
        val cacheField = ktClass.getDeclaredField("groupifyCache")
        cacheField.isAccessible = true
        (cacheField.get(null) as? MutableMap<*, *>)?.clear()
    }

    /**
     * Échappe les `}` utilisés comme littéraux (ICU) sans toucher aux
     * quantificateurs `{n}` / `{n,}` / `{n,m}` ni aux classes `[...]`.
     * Les `\{` déjà échappés sont recopiés tels quels.
     */
    internal fun escapeBareClosingBraces(regex: String): String {
        val out = StringBuilder(regex.length + 16)
        var i = 0
        var inClass = false
        while (i < regex.length) {
            val c = regex[i]
            if (c == '\\' && i + 1 < regex.length) {
                out.append(c).append(regex[i + 1])
                i += 2
                continue
            }
            if (inClass) {
                if (c == ']') inClass = false
                out.append(c)
                i++
                continue
            }
            when (c) {
                '[' -> {
                    inClass = true
                    out.append(c)
                    i++
                }
                '{' -> {
                    val quant = QUANTIFIER.find(regex, i)
                    if (quant != null && quant.range.first == i) {
                        out.append(quant.value)
                        i = quant.range.last + 1
                    } else {
                        out.append("\\{")
                        i++
                    }
                }
                '}' -> {
                    out.append("\\}")
                    i++
                }
                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString()
    }

    private val QUANTIFIER = Regex("""\{\d+(?:,\d*)?\}""")
}
