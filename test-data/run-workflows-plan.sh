#!/bin/bash

echo "=========================================="
echo "Executando Plano de 4 Workflows Distintos"
echo "=========================================="
echo ""

WORKFLOWS_FILE="/home/julio/Codes/YC/yc-platform-v3/exp-robot/test-data/workflows-plan-4-distinct.json"
RESULTS_FILE="/home/julio/Codes/YC/yc-platform-v3/exp-robot/test-data/workflow-results.txt"

# Limpar arquivo de resultados
> $RESULTS_FILE

echo "Total de workflows: 4"
echo "Total de agregados: 3 + 3 + 1 + 2 = 9"
echo "Total de comandos: 12 + 12 + 3 + 6 = 33"
echo ""

# Executar cada workflow
for i in {0..3}; do
  workflow=$(cat $WORKFLOWS_FILE | jq -c ".[$i]")
  workflow_name=$(echo $workflow | jq -r '.workflowName')
  aggregate_count=$(echo $workflow | jq -r '.config.aggregateCount')
  steps_count=$(echo $workflow | jq -r '.steps | length')

  echo "=========================================="
  echo "Workflow $((i+1))/4: $workflow_name"
  echo "Agregados: $aggregate_count"
  echo "Steps: $steps_count"
  echo "Comandos totais: $((aggregate_count * steps_count))"
  echo "=========================================="

  # Executar workflow
  response=$(curl -s -X POST 'http://localhost:8060/workflows/execute?mode=sync' \
    -H "Content-Type: application/json" \
    -d "$workflow")

  # Extrair informações da resposta
  execution_id=$(echo $response | jq -r '.executionId')
  status=$(echo $response | jq -r '.status')
  duration_ms=$(echo $response | jq -r '.durationMs')

  echo "ExecutionId: $execution_id"
  echo "Status: $status"
  echo "Duração: ${duration_ms}ms"
  echo ""

  # Salvar resultado
  echo "$workflow_name|$execution_id|$status|${duration_ms}ms" >> $RESULTS_FILE

  # Aguardar 2 segundos entre workflows
  if [ $i -lt 3 ]; then
    echo "Aguardando 2 segundos antes do próximo workflow..."
    sleep 2
    echo ""
  fi
done

echo "=========================================="
echo "Execução Completa!"
echo "=========================================="
echo ""
echo "Resumo dos Resultados:"
cat $RESULTS_FILE | column -t -s '|'
echo ""
echo "Resultados salvos em: $RESULTS_FILE"
echo ""
echo "Para visualizar métricas HTTP:"
echo "  - Acesse o dashboard: http://localhost:8060/dashboard/timeline-list.html"
echo "  - Ou consulte via API: GET http://localhost:8060/workflows/executions"
