#!/bin/sh
set -eu
cd "$(dirname "$0")"
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
find temporal-common kang-control loki-engine tva-governance temporal-demo -name '*.java' > "$out/sources"
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -d "$out" @"$out/sources"
java -cp "$out" io.github.shoppingnpc.tva.demo.Demo
