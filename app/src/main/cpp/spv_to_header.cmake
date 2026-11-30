if (NOT DEFINED INPUT_SPV OR NOT DEFINED OUTPUT_HDR OR NOT DEFINED VAR_NAME)
    message(FATAL_ERROR "Missing INPUT_SPV, OUTPUT_HDR, or VAR_NAME")
endif()

file(READ "${INPUT_SPV}" _hex HEX)
string(REGEX REPLACE "([0-9a-fA-F][0-9a-fA-F])" "0x\\1," _bytes "${_hex}")
string(REGEX REPLACE ",$" "" _bytes "${_bytes}")

set(_content "// Auto-generated from ${INPUT_SPV}\n")
string(APPEND _content "#pragma once\n")
string(APPEND _content "#include <cstdint>\n\n")
string(APPEND _content "alignas(4) static constexpr uint8_t ${VAR_NAME}[] = {\n")
string(APPEND _content "    ${_bytes}\n")
string(APPEND _content "};\n")

file(WRITE "${OUTPUT_HDR}" "${_content}")
