#!/usr/bin/env bash
# Runs the mod code's unit tests with plain Kotlin: no Android SDK, emulator or Gradle build needed, about a minute.
# Covers lists, downloads, installing, updates, collections, Nexus names and the bottom keyboard and mouse rules. Screens only compile in the GitHub build.
# Uses the Kotlin compiler and JUnit that ship with Gradle 8. GRADLE_LIB=/path/to/gradle/lib picks another one.
set -euo pipefail
cd "$(dirname "$0")/../.."
unset JAVA_TOOL_OPTIONS || true
export LC_ALL=C.UTF-8
if [ -z "${GRADLE_LIB:-}" ]; then
    for d in /opt/gradle*/lib "$(dirname "$(readlink -f "$(command -v gradle || echo /none/bin/gradle)")")/../lib" "$HOME"/.gradle/wrapper/dists/gradle-*/*/gradle-*/lib; do
        if compgen -G "$d/kotlin-compiler-embeddable-*.jar" > /dev/null; then GRADLE_LIB="$d"; break; fi
    done
fi
[ -n "${GRADLE_LIB:-}" ] || { echo "No Gradle with a Kotlin compiler found. Run ./gradlew --version once, or set GRADLE_LIB." >&2; exit 1; }
join() { local IFS=:; echo "$*"; }
shopt -s nullglob
L="$GRADLE_LIB"
compiler=$(join "$L"/kotlin-*.jar "$L"/kotlinx-*.jar "$L"/trove4j*.jar "$L"/annotations-*.jar)
libs=$(join "$L"/kotlin-stdlib-[0-9]*.jar "$L"/junit-4*.jar "$L"/hamcrest-core-*.jar "$L"/commons-*.jar)
out=$(mktemp -d); trap 'rm -rf "$out"' EXIT
S=app/src/main/java/com/skyrimayn; T=app/src/test/java/com/skyrimayn; M=app/src/main/java/app/gamenative/mods
# Parts of two files that need Android or the rest of the app are left out.
python3 -I - "$M/FomodInstaller.kt" "$S/ModManager.kt" "$out" <<'P'
import re, sys
s = open(sys.argv[1]).read()
s = re.sub(r'import app\.gamenative\.data\.\w+\n', '', s)
s = re.sub(r'data class FomodRecipeGenerationResult\(.*?\n\)\n', '', s, flags=re.S)
s = re.sub(r'object FomodRecipeGenerator \{.*?\n\}\n', '', s, flags=re.S)
open(sys.argv[3] + '/FomodInstaller.kt', 'w').write(s)
m = open(sys.argv[2]).read()
f = m[m.index('    fun parseNexusName('):]
f = f[:f.index('\n    }\n') + 7]
open(sys.argv[3] + '/ModManager.kt', 'w').write('package com.skyrimayn\ninternal object ModManager {\n    const val ROOT = "<root>/"\n' + f + '}\n')
P
tests=("$T"/LinkedListTest.kt "$T"/ListFixesShaderTest.kt "$T"/Mj*Test.kt "$T"/Nx*Test.kt "$T"/NexusNamesTest.kt "$T"/KeysPadTest.kt)
java -Xmx3g -cp "$compiler" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -nowarn -no-stdlib -no-reflect -cp "$libs" -d "$out/classes" \
    tools/modjack/stubs/*.kt "$out"/*.kt "$M/FomodEnvironment.kt" "$S/LinkedList.kt" "$S/ListFixes.kt" "$S"/Mj*.kt "$S/NxCollection.kt" "$S/NexusNames.kt" "$S/KeysPad.kt" "${tests[@]}"
names=(); for t in "${tests[@]}"; do names+=("com.skyrimayn.$(basename "$t" .kt)"); done
java -cp "$out/classes:$libs" org.junit.runner.JUnitCore "${names[@]}"
