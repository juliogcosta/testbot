#!/bin/bash

# run-timeline-comparison.sh
# Executa ambas as timelines (Direct e Maestro) e compara métricas
# Autor: Claude Code (Sonnet 4.5)
# Data: 2026-03-07

set -e  # Exit on error

# Cores para output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

# Funções de log
log_info() {
    echo -e "${BLUE}[INFO]${NC} $1"
}

log_success() {
    echo -e "${GREEN}[SUCCESS]${NC} $1"
}

log_warning() {
    echo -e "${YELLOW}[WARNING]${NC} $1"
}

log_error() {
    echo -e "${RED}[ERROR]${NC} $1"
}

# Verificar dependências
check_dependencies() {
    log_info "Verificando dependências..."
    
    if ! command -v curl &> /dev/null; then
        log_error "curl não está instalado"
        exit 1
    fi
    
    if ! command -v jq &> /dev/null; then
        log_warning "jq não está instalado (recomendado para parsing JSON)"
    fi
    
    log_success "Dependências verificadas"
}

# Verificar serviços rodando
check_services() {
    log_info "Verificando serviços..."
    
    # exp-robot
    if ! curl -s http://localhost:8060/health > /dev/null 2>&1; then
        log_error "exp-robot não está rodando (porta 8060)"
        exit 1
    fi
    log_success "exp-robot OK"
    
    # persistence-crs
    if ! curl -s http://localhost:8052/health > /dev/null 2>&1; then
        log_error "persistence-crs não está rodando (porta 8052)"
        exit 1
    fi
    log_success "persistence-crs OK"
    
    # persistence-q
    if ! curl -s -X POST http://localhost:8055/ -H "Content-Type: application/json" -d '{}' > /dev/null 2>&1; then
        log_error "persistence-q não está rodando (porta 8055)"
        exit 1
    fi
    log_success "persistence-q OK"
    
    # maestro (opcional para Timeline Direct)
    if curl -s http://localhost:8035/health > /dev/null 2>&1; then
        log_success "maestro OK (porta 8035)"
        MAESTRO_AVAILABLE=true
    else
        log_warning "maestro NÃO está rodando (porta 8035) - Timeline Maestro será pulada"
        MAESTRO_AVAILABLE=false
    fi
}

# Executar setup obrigatório
run_setup() {
    log_info "Executando setup obrigatório..."
    
    if [ ! -f "./setup-test.sh" ]; then
        log_error "setup-test.sh não encontrado no diretório atual"
        exit 1
    fi
    
    if bash ./setup-test.sh; then
        log_success "Setup completo"
    else
        log_error "Setup falhou"
        exit 1
    fi
}

# Executar Timeline Direct
run_timeline_direct() {
    log_info "Executando Timeline Direct..."
    
    RESPONSE=$(curl -s -X POST http://localhost:8060/workflows/batch/execute-timeline \
        -H "Content-Type: application/json" \
        -d @timeline-4-fases.json)
    
    if command -v jq &> /dev/null; then
        TIMELINE_ID_DIRECT=$(echo "$RESPONSE" | jq -r '.timelineId')
        STATUS=$(echo "$RESPONSE" | jq -r '.status')
    else
        TIMELINE_ID_DIRECT=$(echo "$RESPONSE" | grep -oP '"timelineId"\s*:\s*"\K[^"]+')
        STATUS=$(echo "$RESPONSE" | grep -oP '"status"\s*:\s*"\K[^"]+')
    fi
    
    if [ -z "$TIMELINE_ID_DIRECT" ] || [ "$TIMELINE_ID_DIRECT" == "null" ]; then
        log_error "Falha ao disparar Timeline Direct"
        echo "$RESPONSE"
        exit 1
    fi
    
    log_success "Timeline Direct disparada: $TIMELINE_ID_DIRECT (status: $STATUS)"
    echo "$TIMELINE_ID_DIRECT" > .timeline-direct-id.tmp
    
    log_info "Dashboard: http://localhost:8060/dashboard/timeline.html?timelineId=$TIMELINE_ID_DIRECT"
    log_info "Aguardando conclusão (~3 minutos)..."
    
    # Poll status até completar
    TIMEOUT=300  # 5 minutos
    ELAPSED=0
    while [ $ELAPSED -lt $TIMEOUT ]; do
        STATUS_RESPONSE=$(curl -s "http://localhost:8060/workflows/batch/timeline/$TIMELINE_ID_DIRECT")
        
        if command -v jq &> /dev/null; then
            CURRENT_STATUS=$(echo "$STATUS_RESPONSE" | jq -r '.status')
        else
            CURRENT_STATUS=$(echo "$STATUS_RESPONSE" | grep -oP '"status"\s*:\s*"\K[^"]+')
        fi
        
        if [ "$CURRENT_STATUS" == "COMPLETED" ] || [ "$CURRENT_STATUS" == "FAILED" ]; then
            log_success "Timeline Direct concluída: $CURRENT_STATUS"
            break
        fi
        
        sleep 5
        ELAPSED=$((ELAPSED + 5))
        echo -n "."
    done
    echo ""
    
    if [ $ELAPSED -ge $TIMEOUT ]; then
        log_warning "Timeout aguardando conclusão da Timeline Direct"
    fi
}

# Executar Timeline Maestro
run_timeline_maestro() {
    if [ "$MAESTRO_AVAILABLE" = false ]; then
        log_warning "Pulando Timeline Maestro (Maestro não disponível)"
        return
    fi
    
    log_info "Carregando mapeamento Maestro..."
    
    MAPPING_RESPONSE=$(curl -s -X POST http://localhost:8060/maestro/mappings/load \
        -H "Content-Type: application/json" \
        -d '{"tenantPid": "42f6145z-231y-4af3-9513-4ea11545fe6k"}')
    
    if command -v jq &> /dev/null; then
        MAPPING_STATUS=$(echo "$MAPPING_RESPONSE" | jq -r '.status')
    else
        MAPPING_STATUS=$(echo "$MAPPING_RESPONSE" | grep -oP '"status"\s*:\s*"\K[^"]+')
    fi
    
    if [ "$MAPPING_STATUS" == "loaded" ]; then
        log_success "Mapeamento Maestro carregado"
    else
        log_error "Falha ao carregar mapeamento Maestro"
        echo "$MAPPING_RESPONSE"
        return
    fi
    
    log_info "Executando Timeline Maestro..."
    
    RESPONSE=$(curl -s -X POST http://localhost:8060/workflows/batch/execute-timeline \
        -H "Content-Type: application/json" \
        -d @timeline-4-fases-maestro.json)
    
    if command -v jq &> /dev/null; then
        TIMELINE_ID_MAESTRO=$(echo "$RESPONSE" | jq -r '.timelineId')
        STATUS=$(echo "$RESPONSE" | jq -r '.status')
    else
        TIMELINE_ID_MAESTRO=$(echo "$RESPONSE" | grep -oP '"timelineId"\s*:\s*"\K[^"]+')
        STATUS=$(echo "$RESPONSE" | grep -oP '"status"\s*:\s*"\K[^"]+')
    fi
    
    if [ -z "$TIMELINE_ID_MAESTRO" ] || [ "$TIMELINE_ID_MAESTRO" == "null" ]; then
        log_error "Falha ao disparar Timeline Maestro"
        echo "$RESPONSE"
        return
    fi
    
    log_success "Timeline Maestro disparada: $TIMELINE_ID_MAESTRO (status: $STATUS)"
    echo "$TIMELINE_ID_MAESTRO" > .timeline-maestro-id.tmp
    
    log_info "Dashboard: http://localhost:8060/dashboard/timeline.html?timelineId=$TIMELINE_ID_MAESTRO"
    log_info "Aguardando conclusão (~7 minutos)..."
    
    # Poll status até completar
    TIMEOUT=600  # 10 minutos
    ELAPSED=0
    while [ $ELAPSED -lt $TIMEOUT ]; do
        STATUS_RESPONSE=$(curl -s "http://localhost:8060/workflows/batch/timeline/$TIMELINE_ID_MAESTRO")
        
        if command -v jq &> /dev/null; then
            CURRENT_STATUS=$(echo "$STATUS_RESPONSE" | jq -r '.status')
        else
            CURRENT_STATUS=$(echo "$STATUS_RESPONSE" | grep -oP '"status"\s*:\s*"\K[^"]+')
        fi
        
        if [ "$CURRENT_STATUS" == "COMPLETED" ] || [ "$CURRENT_STATUS" == "FAILED" ]; then
            log_success "Timeline Maestro concluída: $CURRENT_STATUS"
            break
        fi
        
        sleep 5
        ELAPSED=$((ELAPSED + 5))
        echo -n "."
    done
    echo ""
    
    if [ $ELAPSED -ge $TIMEOUT ]; then
        log_warning "Timeout aguardando conclusão da Timeline Maestro"
    fi
}

# Exportar métricas
export_metrics() {
    log_info "Exportando métricas..."
    
    # Timeline Direct
    if [ -f ".timeline-direct-id.tmp" ]; then
        TIMELINE_ID_DIRECT=$(cat .timeline-direct-id.tmp)
        
        curl -s -o "metrics-direct-${TIMELINE_ID_DIRECT}.csv" \
            "http://localhost:8060/metrics/export/http-requests?timelineId=$TIMELINE_ID_DIRECT"
        
        if [ -f "metrics-direct-${TIMELINE_ID_DIRECT}.csv" ]; then
            log_success "Métricas Direct exportadas: metrics-direct-${TIMELINE_ID_DIRECT}.csv"
            ln -sf "metrics-direct-${TIMELINE_ID_DIRECT}.csv" metrics-direct.csv
        fi
    fi
    
    # Timeline Maestro
    if [ -f ".timeline-maestro-id.tmp" ]; then
        TIMELINE_ID_MAESTRO=$(cat .timeline-maestro-id.tmp)
        
        curl -s -o "metrics-maestro-${TIMELINE_ID_MAESTRO}.csv" \
            "http://localhost:8060/metrics/export/http-requests?timelineId=$TIMELINE_ID_MAESTRO"
        
        if [ -f "metrics-maestro-${TIMELINE_ID_MAESTRO}.csv" ]; then
            log_success "Métricas Maestro exportadas: metrics-maestro-${TIMELINE_ID_MAESTRO}.csv"
            ln -sf "metrics-maestro-${TIMELINE_ID_MAESTRO}.csv" metrics-maestro.csv
        fi
    fi
}

# Gerar relatório básico
generate_report() {
    log_info "Gerando relatório comparativo..."
    
    if [ ! -f "metrics-direct.csv" ]; then
        log_warning "Métricas Direct não disponíveis"
        return
    fi
    
    echo ""
    echo "============================================"
    echo "  RELATÓRIO COMPARATIVO - Direct vs Maestro"
    echo "============================================"
    echo ""
    
    # Timeline Direct
    echo "--- Timeline Direct ---"
    DIRECT_COUNT=$(tail -n +2 metrics-direct.csv | wc -l)
    echo "Total de requisições: $DIRECT_COUNT"
    
    if [ -f "metrics-maestro.csv" ]; then
        echo ""
        echo "--- Timeline Maestro ---"
        MAESTRO_COUNT=$(tail -n +2 metrics-maestro.csv | wc -l)
        echo "Total de requisições: $MAESTRO_COUNT"
        
        echo ""
        echo "--- Comparação ---"
        DIFF=$((MAESTRO_COUNT - DIRECT_COUNT))
        PERCENT=$(awk "BEGIN {printf \"%.1f\", ($MAESTRO_COUNT / $DIRECT_COUNT - 1) * 100}")
        echo "Diferença: +$DIFF requisições (+${PERCENT}%)"
    else
        log_warning "Métricas Maestro não disponíveis para comparação"
    fi
    
    echo ""
    echo "Para análise detalhada via Python/Pandas, consulte:"
    echo "  GUIA-RAPIDO-TIMELINES.md (seção 'Comparar Métricas')"
    echo ""
    
    # Cleanup
    rm -f .timeline-direct-id.tmp .timeline-maestro-id.tmp
}

# Main execution
main() {
    echo ""
    echo "╔════════════════════════════════════════════════════════╗"
    echo "║  Timeline Comparison Runner - Direct vs Maestro       ║"
    echo "║  exp-robot - CQRS/BPMN Test Automation                ║"
    echo "╚════════════════════════════════════════════════════════╝"
    echo ""
    
    check_dependencies
    check_services
    run_setup
    
    echo ""
    log_info "Iniciando execução de timelines..."
    echo ""
    
    run_timeline_direct
    run_timeline_maestro
    
    export_metrics
    generate_report
    
    log_success "Execução completa!"
}

# Executar
main
