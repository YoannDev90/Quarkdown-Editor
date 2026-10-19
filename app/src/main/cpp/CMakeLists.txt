cmake_minimum_required(VERSION 3.22.1)
project(quarkdown-ts)

set(GRAMMAR_ROOT grammars/tree-sitter-quarkdown)

add_library(quarkdown-ts SHARED
    quarkdown_ts_jni.c
    ${GRAMMAR_ROOT}/tree-sitter-quarkdown/src/parser.c
    ${GRAMMAR_ROOT}/tree-sitter-quarkdown/src/scanner.c
    ${GRAMMAR_ROOT}/tree-sitter-quarkdown-inline/src/parser.c
    ${GRAMMAR_ROOT}/tree-sitter-quarkdown-inline/src/scanner.c
)

target_include_directories(quarkdown-ts PRIVATE
    third_party/tree-sitter/lib/include
    ${GRAMMAR_ROOT}/tree-sitter-quarkdown/src
    ${GRAMMAR_ROOT}/tree-sitter-quarkdown-inline/src
)

find_library(log-lib log)
target_link_libraries(quarkdown-ts ${log-lib})
