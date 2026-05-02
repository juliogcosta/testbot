# Plano de Execução: 4 Workflows Distintos

## Arquivos Criados

### **Opção 1: Workflows Independentes (array JSON)**
- **`workflows-plan-4-distinct.json`**: Array com 4 workflows independentes
- **`run-workflows-plan.sh`**: Script bash que submete workflows um por um
- **`workflow-results.txt`**: Resultados da execução (gerado automaticamente)

### **Opção 2: Timeline Batch (CICLO 11) - RECOMENDADO**
- **`timeline-4-phases-distinct.json`**: Timeline com 4 fases sequenciais
- **`run-timeline-4-phases.sh`**: Script para executar a timeline completa
- **`last-timeline-id.txt`**: ID da última timeline executada (gerado automaticamente)

---

## Estrutura dos Workflows

### Workflow 1: Fluxo Completo com Ajuste
- **Sequência**: solicitar → ajustar → confirmar → finalizar
- **Agregados**: 3
- **Total de comandos**: 12 (3 × 4)

### Workflow 2: Fluxo com Ocorrência
- **Sequência**: solicitar → confirmar → ocorrencia → finalizar
- **Agregados**: 3
- **Total de comandos**: 12 (3 × 4)

### Workflow 3: Fluxo de Cancelamento
- **Sequência**: solicitar → ajustar → cancelar
- **Agregados**: 1
- **Total de comandos**: 3 (1 × 3)

### Workflow 4: Fluxo Simplificado
- **Sequência**: solicitar → confirmar → finalizar
- **Agregados**: 2
- **Total de comandos**: 6 (2 × 3)

---

## Como Executar

### ⭐ **Opção Recomendada: Timeline Batch (CICLO 11)**

```bash
cd /home/julio/Codes/YC/yc-platform-v3/exp-robot/test-data
./run-timeline-4-phases.sh
```

**Vantagens**:
- ✅ **Execução gerenciada**: Timeline executa as 4 fases sequencialmente
- ✅ **Dashboard em tempo real**: Acompanhe cada fase pelo navegador
- ✅ **Métricas HTTP integradas**: Veja requisições por fase no dashboard
- ✅ **Monitoramento centralizado**: Um único ID para toda a execução
- ✅ **Execução assíncrona**: Timeline roda em background, não bloqueia

O script:
- Submete a timeline completa para execução
- Timeline executa as 4 fases sequencialmente em background
- Exibe dashboard URL e comandos para monitoramento
- Salva timeline ID em `last-timeline-id.txt`

---

### Opção Alternativa: Workflows Independentes (array JSON)

```bash
cd /home/julio/Codes/YC/yc-platform-v3/exp-robot/test-data
./run-workflows-plan.sh
```

O script:
- Executa os 4 workflows sequencialmente (um por um)
- Aguarda 2 segundos entre cada workflow
- Exibe progresso em tempo real
- Salva resultados em `workflow-results.txt`

**Limitações**:
- ❌ Sem dashboard integrado
- ❌ Sem métricas por fase
- ❌ 4 IDs de execução separados (um por workflow)

### Opção 2: Execução Manual (Workflow por Workflow)

```bash
# Workflow 1
cat workflows-plan-4-distinct.json | jq '.[0]' | \
  curl -X POST 'http://localhost:8060/workflows/execute?mode=sync' \
  -H "Content-Type: application/json" -d @- | jq .

# Workflow 2
cat workflows-plan-4-distinct.json | jq '.[1]' | \
  curl -X POST 'http://localhost:8060/workflows/execute?mode=sync' \
  -H "Content-Type: application/json" -d @- | jq .

# Workflow 3
cat workflows-plan-4-distinct.json | jq '.[2]' | \
  curl -X POST 'http://localhost:8060/workflows/execute?mode=sync' \
  -H "Content-Type: application/json" -d @- | jq .

# Workflow 4
cat workflows-plan-4-distinct.json | jq '.[3]' | \
  curl -X POST 'http://localhost:8060/workflows/execute?mode=sync' \
  -H "Content-Type: application/json" -d @- | jq .
```

### Opção 3: Execução em Loop

```bash
for workflow in $(cat workflows-plan-4-distinct.json | jq -c '.[]'); do
  echo "Executando workflow..."
  echo $workflow | curl -X POST 'http://localhost:8060/workflows/execute?mode=sync' \
    -H "Content-Type: application/json" -d @- | jq '{executionId, status, durationMs}'
  sleep 2
done
```

---

## Monitoramento da Timeline Batch

### 1. Dashboard Web Interativo (RECOMENDADO)

```bash
# Pegar o timeline ID da última execução
TIMELINE_ID=$(cat last-timeline-id.txt)

# Abrir no navegador
xdg-open "http://localhost:8060/dashboard/timeline.html?timelineId=$TIMELINE_ID"
```

O dashboard mostra:
- ✅ **Progresso geral** da timeline (%)
- ✅ **Status de cada fase** (PENDING, RUNNING, COMPLETED)
- ✅ **Métricas de cada fase** (duração, workflows executados, taxa de sucesso)
- ✅ **Requisições HTTP por fase** (PERSISTENCE_CRS, PERSISTENCE_Q)
- ✅ **Auto-refresh** a cada 2 segundos

### 2. Dashboard Lista (Ver Todas as Timelines)

```bash
xdg-open "http://localhost:8060/dashboard/timeline-list.html"
```

### 3. Via API REST

```bash
# Status geral da timeline
TIMELINE_ID=$(cat last-timeline-id.txt)
curl -s http://localhost:8060/workflows/batch/timeline/$TIMELINE_ID | jq .

# Status resumido
curl -s http://localhost:8060/workflows/batch/timeline/$TIMELINE_ID | jq '{status, progress, currentPhaseIndex, phases: [.phases[] | {phaseId, status, progress}]}'

# Métricas HTTP da timeline
curl -s http://localhost:8060/timeline/$TIMELINE_ID/http-requests | jq .

# Métricas HTTP de uma fase específica
curl -s "http://localhost:8060/timeline/$TIMELINE_ID/http-requests?phaseIndex=0" | jq .
```

---

## Visualização de Resultados (Workflows Independentes)

### 1. Via Logs

```bash
# Ver logs de investigação
tail -f /tmp/exp-robot.log | grep -E "(INVESTIGAÇÃO|solicitar|ajustar|confirmar|finalizar|ocorrencia|cancelar)"

# Ver requisições HTTP
tail -f /tmp/exp-robot.log | grep -E "PERSISTENCE_(CRS|Q)"
```

### 2. Via Dashboard Timeline

Acesse: `http://localhost:8060/dashboard/timeline-list.html`

- Ver lista de timelines executadas
- Ver métricas HTTP por fase
- Ver duração e taxa de sucesso

### 3. Via API REST

```bash
# Listar todas as execuções
curl -s http://localhost:8060/workflows/executions | jq '.[] | {workflowName, status, durationMs}'

# Detalhes de uma execução específica
curl -s http://localhost:8060/workflows/{executionId} | jq .

# Métricas HTTP de uma timeline
curl -s http://localhost:8060/timeline/{timelineId}/http-requests | jq .
```

---

## Estatísticas Esperadas

- **Total de workflows**: 4
- **Total de agregados criados**: 9 (3 + 3 + 1 + 2)
- **Total de comandos executados**: 33 (12 + 12 + 3 + 6)
- **Queries PERSISTENCE_Q esperadas**: ~18 (2 por comando solicitar = 2 × 9)
- **Comandos PERSISTENCE_CRS esperados**: 33 (todos os comandos)

---

## Troubleshooting

### Erro: "Especificações não carregadas"

Execute o setup antes:
```bash
cd /home/julio/Codes/YC/yc-platform-v3/exp-robot
./setup-test.sh
```

### Erro: Connection refused (8060)

Inicie o exp-robot:
```bash
cd /home/julio/Codes/YC/yc-platform-v3/exp-robot
mvn spring-boot:run
```

### Workflows falhando

Verifique os logs:
```bash
tail -100 /tmp/exp-robot.log
```

---

## Limpeza

Para limpar os dados de teste:

```bash
# Limpar resultados
rm workflow-results.txt

# Limpar mapeamentos virtuais (CUIDADO: remove todos os mapeamentos)
rm -f /home/julio/Codes/YC/yc-platform-v3/exp-robot/data/virtual-aggregates-*.json
```
