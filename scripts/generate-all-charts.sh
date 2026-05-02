#!/bin/bash
#
# Gera gráficos para todas as timelines em results/ ou para uma timeline específica
#
# Usage:
#   ./scripts/generate-all-charts.sh              # Processa todas as timelines
#   ./scripts/generate-all-charts.sh <timeline_id> # Processa apenas uma timeline
#

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RESULTS_DIR="$SCRIPT_DIR/../results"
SPECIFIC_TIMELINE="$1"

# Verificar se diretório results existe
if [ ! -d "$RESULTS_DIR" ]; then
    echo "❌ Diretório results/ não encontrado!"
    exit 1
fi

# Se timeline específico foi passado, validar
if [ -n "$SPECIFIC_TIMELINE" ]; then
    if [ ! -d "$RESULTS_DIR/$SPECIFIC_TIMELINE" ]; then
        echo "❌ Timeline não encontrado: $SPECIFIC_TIMELINE"
        echo "📁 Diretório esperado: $RESULTS_DIR/$SPECIFIC_TIMELINE"
        exit 1
    fi

    echo "=========================================="
    echo " GERAÇÃO DE GRÁFICOS - TIMELINE ESPECÍFICA"
    echo "=========================================="
    echo "📊 Timeline: $SPECIFIC_TIMELINE"
    echo

    if python3 "$SCRIPT_DIR/generate-charts.py" "$SPECIFIC_TIMELINE"; then
        echo
        echo "=========================================="
        echo "✅ Gráficos gerados com sucesso!"
        echo "📁 Localização: results/$SPECIFIC_TIMELINE/charts/"
        echo "=========================================="
        exit 0
    else
        echo
        echo "=========================================="
        echo "❌ Falha ao gerar gráficos"
        echo "=========================================="
        exit 1
    fi
fi

# Modo: processar todas as timelines
echo "=========================================="
echo " GERAÇÃO DE GRÁFICOS - TODAS AS TIMELINES"
echo "=========================================="
echo

# Contar timelines
total_timelines=$(find "$RESULTS_DIR" -maxdepth 1 -type d ! -name results | wc -l)

if [ "$total_timelines" -eq 0 ]; then
    echo "⚠️  Nenhuma timeline encontrada em results/"
    exit 0
fi

echo "📊 Encontradas $total_timelines timelines"
echo

# Processar cada timeline
success=0
failed=0

for timeline_dir in "$RESULTS_DIR"/*; do
    if [ ! -d "$timeline_dir" ]; then
        continue
    fi

    timeline_id=$(basename "$timeline_dir")

    echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
    echo "📈 Processando: $timeline_id"
    echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"

    if python3 "$SCRIPT_DIR/generate-charts.py" "$timeline_id"; then
        echo "✅ Sucesso: $timeline_id"
        ((success++))
    else
        echo "❌ Falha: $timeline_id"
        ((failed++))
    fi

    echo
done

echo "=========================================="
echo " RESUMO"
echo "=========================================="
echo "Total de timelines: $total_timelines"
echo "Sucesso: $success"
echo "Falhas: $failed"
echo "=========================================="

if [ "$failed" -gt 0 ]; then
    exit 1
fi

exit 0
