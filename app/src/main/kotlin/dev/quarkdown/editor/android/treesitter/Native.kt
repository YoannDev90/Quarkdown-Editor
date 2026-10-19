package dev.quarkdown.editor.android.treesitter

object Native {
    init {
        System.loadLibrary("quarkdown-ts")
    }

    external fun quarkdownLanguage(): Long

    external fun quarkdownInlineLanguage(): Long
}
