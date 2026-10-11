cmake_minimum_required(VERSION 3.22.1)
project(quarkdown-ts)

add_library(quarkdown-ts SHARED
    quarkdown_ts_jni.c
    grammars/block/src/parser.c
    grammars/block/src/scanner.c
    grammars/inline/src/parser.c
    grammars/inline/src/scanner.c
)

target_include_directories(quarkdown-ts PRIVATE
    third_party
    grammars/block/src
    grammars/inline/src
)

find_library(log-lib log)
target_link_libraries(quarkdown-ts ${log-lib})
