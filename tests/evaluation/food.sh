#!/usr/bin/env bash
# Measures how well a model recognises food (services/photo-analysis/evaluation/README.md).
# Usage: food.sh <url of an Ollama server> <model> <report.md>
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
url=${1:?} model=${2:?} report=$(realpath -m "${3:?}")
module=services/photo-analysis/adapters-out
./mvnw -B -ntp -q install -DskipTests -Djacoco.skip -pl "$module" -am
./mvnw -B -ntp -q org.codehaus.mojo:exec-maven-plugin:3.6.3:java -pl "$module" -Dexec.classpathScope=test \
  -Dexec.mainClass=io.github.adrianrevilla009.vivara.photoanalysis.adapters.outbound.FoodEvaluationKt \
  -Dexec.args="$url $model $PWD/services/photo-analysis/evaluation $report"
cat "$report"
