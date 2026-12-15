#!/usr/bin/env bash
# Instala no repositorio Maven local a biblioteca jsc (teste exato de Fisher),
# que nao existe em repositorio publico. As classes sao extraidas do
# MASSA_v099.jar de 2018, que continua no historico do git (commit 0a920ff).
# Uso: scripts/install-legacy-libs.sh   (na raiz do repositorio)
set -euo pipefail
MVN="${MVN:-sh ./mvnw}"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
git show 0a920ff:MASSA_v099.jar > "$work/massa-2018.jar"
mkdir "$work/x"
(cd "$work/x" && unzip -q "$work/massa-2018.jar" 'jsc/*')
(cd "$work/x" && jar cf "$work/jsc.jar" jsc)
$MVN -q install:install-file -Dfile="$work/jsc.jar" \
  -DgroupId=jsc -DartifactId=jsc -Dversion=legacy-2018 -Dpackaging=jar
echo "jsc instalado como jsc:jsc:legacy-2018"
