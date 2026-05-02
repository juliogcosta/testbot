#!/bin/bash

# monitor-logs.sh
# Monitora logs de erro nos 4 microservices (exp-robot, maestro, persistence-crs, persistence-q)
# Autor: Claude Code
# Data: 2026-03-09

set -e

# Cores para output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
CYAN='\033[0;36m'
NC='\033[0m' # No Color

# Arquivos de log
LOG_EXP_ROBOT="/tmp/exp-robot.log"
LOG_MAESTRO="/tmp/maestro.log"
LOG_PERSISTENCE_CRS="/tmp/persistencecrs.log"
LOG_PERSISTENCE_Q="/tmp/persistenceq.log"

# Timestamp de início do monitoramento (ignorar logs anteriores)
START_TIME=$(date +%s)

# Função para exibir cabeçalho
print_header() {
    echo ""
    echo -e "${CYAN}╔════════════════════════════════════════════════════════╗${NC}"
    echo -e "${CYAN}║        Monitor de Logs - 4 Microservices              ║${NC}"
    echo -e "${CYAN}║  exp-robot | maestro | persistence-crs | persistence-q ║${NC}"
    echo -e "${CYAN}╚════════════════════════════════════════════════════════╝${NC}"
    echo ""
    echo -e "${BLUE}[INFO]${NC} Iniciando monitoramento a partir de: $(date '+%Y-%m-%d %H:%M:%S')"
    echo -e "${BLUE}[INFO]${NC} Logs anteriores serão ignorados"
    echo ""
}

# Função para verificar existência dos logs
check_logs() {
    local all_exist=true

    echo -e "${BLUE}[INFO]${NC} Verificando arquivos de log..."

    if [ -f "$LOG_EXP_ROBOT" ]; then
        echo -e "${GREEN}[✓]${NC} exp-robot.log encontrado"
    else
        echo -e "${YELLOW}[!]${NC} exp-robot.log NÃO encontrado (será criado quando serviço iniciar)"
        all_exist=false
    fi

    if [ -f "$LOG_MAESTRO" ]; then
        echo -e "${GREEN}[✓]${NC} maestro.log encontrado"
    else
        echo -e "${YELLOW}[!]${NC} maestro.log NÃO encontrado (será criado quando serviço iniciar)"
        all_exist=false
    fi

    if [ -f "$LOG_PERSISTENCE_CRS" ]; then
        echo -e "${GREEN}[✓]${NC} persistencecrs.log encontrado"
    else
        echo -e "${YELLOW}[!]${NC} persistencecrs.log NÃO encontrado (será criado quando serviço iniciar)"
        all_exist=false
    fi

    if [ -f "$LOG_PERSISTENCE_Q" ]; then
        echo -e "${GREEN}[✓]${NC} persistenceq.log encontrado"
    else
        echo -e "${YELLOW}[!]${NC} persistenceq.log NÃO encontrado (será criado quando serviço iniciar)"
        all_exist=false
    fi

    echo ""
}

# Função para obter offset atual dos logs (ignorar linhas anteriores)
get_current_offsets() {
    OFFSET_EXP_ROBOT=0
    OFFSET_MAESTRO=0
    OFFSET_PERSISTENCE_CRS=0
    OFFSET_PERSISTENCE_Q=0

    [ -f "$LOG_EXP_ROBOT" ] && OFFSET_EXP_ROBOT=$(wc -l < "$LOG_EXP_ROBOT")
    [ -f "$LOG_MAESTRO" ] && OFFSET_MAESTRO=$(wc -l < "$LOG_MAESTRO")
    [ -f "$LOG_PERSISTENCE_CRS" ] && OFFSET_PERSISTENCE_CRS=$(wc -l < "$LOG_PERSISTENCE_CRS")
    [ -f "$LOG_PERSISTENCE_Q" ] && OFFSET_PERSISTENCE_Q=$(wc -l < "$LOG_PERSISTENCE_Q")

    echo -e "${BLUE}[INFO]${NC} Offsets iniciais (linhas a ignorar):"
    echo "  exp-robot: $OFFSET_EXP_ROBOT"
    echo "  maestro: $OFFSET_MAESTRO"
    echo "  persistence-crs: $OFFSET_PERSISTENCE_CRS"
    echo "  persistence-q: $OFFSET_PERSISTENCE_Q"
    echo ""
}

# Função para monitorar um log específico
monitor_log() {
    local log_file=$1
    local service_name=$2
    local offset=$3
    local color=$4

    if [ ! -f "$log_file" ]; then
        return
    fi

    # Ler apenas linhas novas (após offset)
    tail -n +$((offset + 1)) "$log_file" 2>/dev/null | while IFS= read -r line; do
        # Filtrar linhas com ERROR, WARN, Exception, Failed, ou palavras-chave críticas
        if echo "$line" | grep -qiE "ERROR|WARN|Exception|Failed|RuntimeException|NullPointer|EventAlreadyConsumedException|ExecutionContext"; then
            echo -e "${color}[${service_name}]${NC} $line"
        fi
    done
}

# Função principal de monitoramento contínuo
start_monitoring() {
    echo -e "${GREEN}[MONITOR ATIVO]${NC} Monitorando logs em tempo real..."
    echo -e "${YELLOW}[DICA]${NC} Pressione Ctrl+C para parar"
    echo ""
    echo "────────────────────────────────────────────────────────"
    echo ""

    # Loop infinito monitorando novos logs
    while true; do
        # Monitorar cada log e exibir apenas novas linhas com erros/warnings
        if [ -f "$LOG_EXP_ROBOT" ]; then
            CURRENT_LINES=$(wc -l < "$LOG_EXP_ROBOT")
            if [ $CURRENT_LINES -gt $OFFSET_EXP_ROBOT ]; then
                tail -n +$((OFFSET_EXP_ROBOT + 1)) "$LOG_EXP_ROBOT" | grep -iE "ERROR|WARN|Exception|Failed|RuntimeException|NullPointer|EventAlreadyConsumedException|ExecutionContext" | while IFS= read -r line; do
                    echo -e "${BLUE}[exp-robot]${NC} $line"
                done
                OFFSET_EXP_ROBOT=$CURRENT_LINES
            fi
        fi

        if [ -f "$LOG_MAESTRO" ]; then
            CURRENT_LINES=$(wc -l < "$LOG_MAESTRO")
            if [ $CURRENT_LINES -gt $OFFSET_MAESTRO ]; then
                tail -n +$((OFFSET_MAESTRO + 1)) "$LOG_MAESTRO" | grep -iE "ERROR|WARN|Exception|Failed|RuntimeException|NullPointer|EventAlreadyConsumedException|ExecutionContext|✅ CONTEXT|⚠️ CONTEXT|🗑️ CONTEXT|➡️ ICE" | while IFS= read -r line; do
                    echo -e "${GREEN}[maestro]${NC} $line"
                done
                OFFSET_MAESTRO=$CURRENT_LINES
            fi
        fi

        if [ -f "$LOG_PERSISTENCE_CRS" ]; then
            CURRENT_LINES=$(wc -l < "$LOG_PERSISTENCE_CRS")
            if [ $CURRENT_LINES -gt $OFFSET_PERSISTENCE_CRS ]; then
                tail -n +$((OFFSET_PERSISTENCE_CRS + 1)) "$LOG_PERSISTENCE_CRS" | grep -iE "ERROR|WARN|Exception|Failed|RuntimeException|NullPointer" | while IFS= read -r line; do
                    echo -e "${YELLOW}[persistence-crs]${NC} $line"
                done
                OFFSET_PERSISTENCE_CRS=$CURRENT_LINES
            fi
        fi

        if [ -f "$LOG_PERSISTENCE_Q" ]; then
            CURRENT_LINES=$(wc -l < "$LOG_PERSISTENCE_Q")
            if [ $CURRENT_LINES -gt $OFFSET_PERSISTENCE_Q ]; then
                tail -n +$((OFFSET_PERSISTENCE_Q + 1)) "$LOG_PERSISTENCE_Q" | grep -iE "ERROR|WARN|Exception|Failed|RuntimeException|NullPointer" | while IFS= read -r line; do
                    echo -e "${RED}[persistence-q]${NC} $line"
                done
                OFFSET_PERSISTENCE_Q=$CURRENT_LINES
            fi
        fi

        sleep 1
    done
}

# Main execution
main() {
    print_header
    check_logs
    get_current_offsets
    start_monitoring
}

# Trap Ctrl+C para encerramento limpo
trap 'echo -e "\n${YELLOW}[INFO]${NC} Monitoramento interrompido pelo usuário"; exit 0' INT

# Executar
main
