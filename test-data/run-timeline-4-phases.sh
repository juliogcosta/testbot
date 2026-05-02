#!/bin/bash

echo "=========================================="
echo "Executando Timeline Batch: 4 Fases Distintas"
echo "=========================================="
echo ""

TIMELINE_FILE="/home/julio/Codes/YC/yc-platform-v3/exp-robot/test-data/timeline-4-phases-distinct.json"

echo "Estrutura da Timeline:"
echo "  - Fase 1: Fluxo completo com ajuste (3 execuções × 4 comandos = 12 comandos)"
echo "  - Fase 2: Fluxo com ocorrência (3 execuções × 4 comandos = 12 comandos)"
echo "  - Fase 3: Fluxo de cancelamento (1 execução × 3 comandos = 3 comandos)"
echo "  - Fase 4: Fluxo simplificado (2 execuções × 3 comandos = 6 comandos)"
echo ""
echo "Total: 4 fases | 9 execuções de workflows | 33 comandos"
echo "Tempo estimado: ~33-40 segundos"
echo ""

# Executar timeline
echo "Submetendo timeline para execução..."
echo ""

response=$(curl -s -X POST 'http://localhost:8060/workflows/batch/execute-timeline' \
  -H "Content-Type: application/json" \
  -d @$TIMELINE_FILE)

# Extrair timelineId
timeline_id=$(echo $response | jq -r '.timelineId')

if [ "$timeline_id" = "null" ] || [ -z "$timeline_id" ]; then
  echo "❌ ERRO ao executar timeline:"
  echo $response | jq .
  exit 1
fi

echo "✅ Timeline submetida com sucesso!"
echo ""
echo "Timeline ID: $timeline_id"
echo "Status: RUNNING"
echo ""

# Salvar timeline ID em arquivo para referência
echo $timeline_id > /home/julio/Codes/YC/yc-platform-v3/exp-robot/test-data/last-timeline-id.txt

echo "=========================================="
echo "Monitoramento"
echo "=========================================="
echo ""
echo "A timeline está executando em background (fases sequenciais)."
echo ""
echo "Opções para acompanhar:"
echo ""
echo "1. Dashboard Web:"
echo "   http://localhost:8060/dashboard/timeline.html?timelineId=$timeline_id"
echo ""
echo "2. Dashboard Lista:"
echo "   http://localhost:8060/dashboard/timeline-list.html"
echo ""
echo "3. Via API (consultar status):"
echo "   curl -s http://localhost:8060/workflows/batch/timeline/$timeline_id | jq ."
echo ""
echo "4. Via Logs (acompanhar execução):"
echo "   tail -f /tmp/exp-robot.log | grep -E '(Fase|INVESTIGAÇÃO|solicitar|ajustar|confirmar|finalizar|ocorrencia|cancelar)'"
echo ""
echo "5. Métricas HTTP da timeline:"
echo "   curl -s http://localhost:8060/timeline/$timeline_id/http-requests | jq ."
echo ""

# Aguardar 2 segundos e mostrar status inicial
sleep 2

echo "=========================================="
echo "Status Inicial (após 2s)"
echo "=========================================="

status_response=$(curl -s http://localhost:8060/workflows/batch/timeline/$timeline_id)
status=$(echo $status_response | jq -r '.status')
current_phase=$(echo $status_response | jq -r '.currentPhaseIndex // "N/A"')
total_phases=$(echo $status_response | jq -r '.phases | length')

echo "Status: $status"
echo "Fase atual: $current_phase / $total_phases"
echo ""

# Mostrar fases
echo "Fases:"
echo $status_response | jq -r '.phases[] | "  - Fase \(.phaseId): \(.status) | \(.phaseName)"'
echo ""

echo "=========================================="
echo "Próximos Passos"
echo "=========================================="
echo ""
echo "A timeline continuará executando em background."
echo "Use os comandos acima para monitorar o progresso."
echo ""
echo "Timeline ID salvo em: test-data/last-timeline-id.txt"
