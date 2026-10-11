; Coloration syntaxique Quarkdown (en ligne).
; Adapté depuis zed-quarkdown — grammars/quarkdown/tree-sitter-quarkdown-inline/queries/highlights.scm
; (captures conservées ; la palette est appliquée côté Kotlin, voir QuarkdownHighlighter).
; Les motifs conceal / #set! / #offset! / #eq? sont retirés : Compose ne les supporte pas.

(code_span) @markup.raw

(emphasis) @markup.italic

(strong_emphasis) @markup.strong

(strikethrough) @markup.strikethrough

[
  (inline_link)
  (shortcut_link)
  (collapsed_reference_link)
  (full_reference_link)
  (image)
] @markup.link

[
  (link_destination)
  (uri_autolink)
  (email_autolink)
] @markup.link.url

[
  (link_label)
  (link_text)
  (link_title)
  (image_description)
] @markup.link.label

[
  (backslash_escape)
  (hard_line_break)
] @string.escape
