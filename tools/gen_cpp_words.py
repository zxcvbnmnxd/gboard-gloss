#!/usr/bin/env python3
"""Build the C++ completion word list from the NDK's libc++ headers.

Usage:
  python3 tools/gen_cpp_words.py /path/to/android-ndk-r29 [out.tsv]

Every identifier the editor may complete is written one per line: language
keywords, libc++ type/function names, and the printf-style C library names.
"""
import os
import re
import sys

KEYWORDS = """
alignas alignof and and_eq asm auto bitand bitor bool break case catch char char8_t
char16_t char32_t class compl concept const consteval constexpr constinit const_cast
continue co_await co_return co_yield decltype default delete do double dynamic_cast
else enum explicit export extern false float for friend goto if inline int long mutable
namespace new noexcept not not_eq nullptr operator or or_eq private protected public
register reinterpret_cast requires return short signed sizeof static static_assert
static_cast struct switch template this thread_local throw true try typedef typeid
typename union unsigned using virtual void volatile wchar_t while xor xor_eq
override final size_t ssize_t ptrdiff_t int8_t int16_t int32_t int64_t uint8_t uint16_t
uint32_t uint64_t intptr_t uintptr_t nullptr_t max_align_t byte
std vector string wstring map unordered_map set unordered_set list deque array queue
stack pair tuple optional variant any function shared_ptr unique_ptr weak_ptr make_shared
make_unique move forward swap begin end size empty clear push_back emplace_back pop_back
insert erase find count sort reverse iterator const_iterator auto_ptr span string_view
cout cin cerr endl printf scanf malloc free memcpy memset strlen strcmp strcpy sprintf snprintf
""".split()

# Skip libc++ internals, macros and phrases that would only add noise.
REJECT = set("""
if for while switch return sizeof alignof decltype noexcept throw static_cast
reinterpret_cast const_cast dynamic_cast typeid new delete case catch try
""".split())

PATTERNS = [
    re.compile(r"\b(?:class|struct|enum(?:\s+class)?|union)\s+(?:alignas\([^)]*\)\s*)?([A-Za-z_]\w*)"),
    re.compile(r"#\s*define\s+([A-Za-z_]\w*)"),
    re.compile(r"\busing\s+([A-Za-z_]\w*)\s*="),
    re.compile(r"\btypedef\s+[^;{}\n]+?\s+([A-Za-z_]\w*)\s*;"),
    re.compile(r"\b([a-z][A-Za-z0-9_]{2,})\s*\("),
]

STOP = set("""
define undef include ifdef ifndef endif pragma error warning line
printf scanf return static_cast reinterpret_cast const_cast dynamic_cast
""".split())


def scan(root, out):
    for dirpath, _, files in os.walk(root):
        for name in files:
            if not name.endswith((".h", ".hpp", ".inc", ".def", ".ipp")):
                continue
            path = os.path.join(dirpath, name)
            try:
                text = open(path, encoding="utf-8", errors="ignore").read()
            except OSError:
                continue
            for pat in PATTERNS:
                for m in pat.finditer(text):
                    word = m.group(1)
                    if len(word) < 2 or len(word) > 40:
                        continue
                    if word.startswith("_") or word in STOP or word in REJECT:
                        continue
                    if word.isupper() and len(word) > 12:
                        continue
                    out.add(word)


CLIB_PATTERNS = [
    re.compile(r"\b([a-z][a-z0-9_]{2,})\s*\("),
    re.compile(r"\btypedef\s+[^;{}\n]+?\s+([A-Za-z_]\w*)\s*;"),
]


def scan_c(root, out):
    for dirpath, _, files in os.walk(root):
        if "c++" in dirpath:
            continue
        for name in files:
            if not name.endswith(".h"):
                continue
            path = os.path.join(dirpath, name)
            try:
                text = open(path, encoding="utf-8", errors="ignore").read()
            except OSError:
                continue
            for pat in CLIB_PATTERNS:
                for m in pat.finditer(text):
                    word = m.group(1)
                    if len(word) < 3 or len(word) > 32:
                        continue
                    if word.startswith("_") or word in STOP or word in REJECT:
                        continue
                    out.add(word)


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 1
    ndk = sys.argv[1]
    out_path = sys.argv[2] if len(sys.argv) > 2 else "app/src/main/assets/cpp_words.tsv"
    roots = []
    clibs = []
    for prebuilt in os.listdir(os.path.join(ndk, "toolchains", "llvm", "prebuilt")):
        base = os.path.join(ndk, "toolchains", "llvm", "prebuilt", prebuilt, "sysroot", "usr", "include")
        if os.path.isdir(os.path.join(base, "c++", "v1")):
            roots.append(os.path.join(base, "c++", "v1"))
            clibs.append(base)
            break
    if not roots:
        print("libc++ headers not found under", ndk)
        return 1
    words = set(KEYWORDS)
    for r in roots:
        scan(r, words)
    # C library function names (sleep, printf, strstr, ...) live in the sysroot headers.
    for r in clibs:
        scan_c(r, words)
    lines = sorted(w for w in words if w and not w.startswith("_"))
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    with open(out_path, "w", encoding="utf-8") as f:
        f.write("# C++ completion words generated from NDK libc++ headers\n")
        f.write("\n".join(lines))
        f.write("\n")
    print("wrote %d words to %s" % (len(lines), out_path))
    return 0


if __name__ == "__main__":
    sys.exit(main())
