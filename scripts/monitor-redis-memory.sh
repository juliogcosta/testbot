#!/bin/bash

################################################################################
# Script: monitor-redis-memory.sh
# Descrição: Monitora uso de memória do Redis (localhost:6381) a cada minuto
# Uso: ./monitor-redis-memory.sh [--log-file <arquivo>]
################################################################################

# Configurações
REDIS_HOST="localhost"
REDIS_PORT="6381"
INTERVAL_SECONDS=60
LOG_FILE=""

# Parse argumentos
while [[ $# -gt 0 ]]; do
    case $1 in
        --log-file)
            LOG_FILE="$2"
            shift 2
            ;;
        --interval)
            INTERVAL_SECONDS="$2"
            shift 2
            ;;
        --help|-h)
            echo "Uso: $0 [--log-file <arquivo>] [--interval <segundos>]"
            echo ""
            echo "Opções:"
            echo "  --log-file <arquivo>   Salvar output em arquivo (opcional)"
            echo "  --interval <segundos>  Intervalo entre medições (padrão: 60)"
            echo "  --help, -h             Mostrar esta ajuda"
            echo ""
            echo "Exemplos:"
            echo "  $0"
            echo "  $0 --log-file redis-memory.log"
            echo "  $0 --interval 30 --log-file redis-memory.log"
            exit 0
            ;;
        *)
            echo "Opção desconhecida: $1"
            echo "Use --help para ver opções disponíveis"
            exit 1
            ;;
    esac
done

# Verificar se redis-cli está disponível
if ! command -v redis-cli &> /dev/null; then
    echo "ERRO: redis-cli não encontrado. Instale o Redis CLI."
    exit 1
fi

# Testar conectividade
if ! redis-cli -h "$REDIS_HOST" -p "$REDIS_PORT" PING &> /dev/null; then
    echo "ERRO: Não foi possível conectar ao Redis em $REDIS_HOST:$REDIS_PORT"
    echo "Verifique se o Redis está rodando e acessível."
    exit 1
fi

# Função para formatar bytes em formato legível
format_bytes() {
    local bytes=$1
    if [[ $bytes -lt 1024 ]]; then
        echo "${bytes}B"
    elif [[ $bytes -lt 1048576 ]]; then
        echo "$(awk "BEGIN {printf \"%.2f\", $bytes/1024}")KB"
    elif [[ $bytes -lt 1073741824 ]]; then
        echo "$(awk "BEGIN {printf \"%.2f\", $bytes/1048576}")MB"
    else
        echo "$(awk "BEGIN {printf \"%.2f\", $bytes/1073741824}")GB"
    fi
}

# Função para obter métricas de memória
get_memory_stats() {
    local timestamp=$(date '+%Y-%m-%d %H:%M:%S')

    # Obter informações de memória do Redis
    local memory_info=$(redis-cli -h "$REDIS_HOST" -p "$REDIS_PORT" INFO memory)

    # Extrair métricas principais
    local used_memory=$(echo "$memory_info" | grep "^used_memory:" | cut -d':' -f2 | tr -d '\r')
    local used_memory_human=$(echo "$memory_info" | grep "^used_memory_human:" | cut -d':' -f2 | tr -d '\r')
    local used_memory_rss=$(echo "$memory_info" | grep "^used_memory_rss:" | cut -d':' -f2 | tr -d '\r')
    local used_memory_peak=$(echo "$memory_info" | grep "^used_memory_peak:" | cut -d':' -f2 | tr -d '\r')
    local used_memory_peak_human=$(echo "$memory_info" | grep "^used_memory_peak_human:" | cut -d':' -f2 | tr -d '\r')
    local mem_fragmentation_ratio=$(echo "$memory_info" | grep "^mem_fragmentation_ratio:" | cut -d':' -f2 | tr -d '\r')
    local total_system_memory=$(echo "$memory_info" | grep "^total_system_memory:" | cut -d':' -f2 | tr -d '\r')

    # Obter informações adicionais
    local dbsize=$(redis-cli -h "$REDIS_HOST" -p "$REDIS_PORT" DBSIZE | tr -d '\r')

    # Calcular percentual de uso (se total_system_memory disponível)
    local usage_percent="N/A"
    if [[ -n "$total_system_memory" && "$total_system_memory" -gt 0 ]]; then
        usage_percent=$(awk "BEGIN {printf \"%.2f%%\", ($used_memory/$total_system_memory)*100}")
    fi

    # Formatar output
    local output="[$timestamp] Redis Memory Stats (${REDIS_HOST}:${REDIS_PORT})
  Used Memory:        ${used_memory_human} (${used_memory} bytes)
  Used Memory RSS:    $(format_bytes $used_memory_rss)
  Peak Memory:        ${used_memory_peak_human}
  Fragmentation:      ${mem_fragmentation_ratio}
  Keys (DBSIZE):      ${dbsize}
  System Memory:      $(format_bytes $total_system_memory)
  Usage:              ${usage_percent}
  ───────────────────────────────────────────────────────"

    echo "$output"

    # Salvar em arquivo se especificado
    if [[ -n "$LOG_FILE" ]]; then
        echo "$output" >> "$LOG_FILE"
    fi
}

# Função para cleanup ao sair
cleanup() {
    echo ""
    echo "Monitoramento interrompido."
    if [[ -n "$LOG_FILE" ]]; then
        echo "Logs salvos em: $LOG_FILE"
    fi
    exit 0
}

# Configurar trap para Ctrl+C
trap cleanup SIGINT SIGTERM

# Banner inicial
echo "========================================="
echo " MONITOR DE MEMÓRIA REDIS"
echo "========================================="
echo "Redis:      ${REDIS_HOST}:${REDIS_PORT}"
echo "Intervalo:  ${INTERVAL_SECONDS}s"
if [[ -n "$LOG_FILE" ]]; then
    echo "Log File:   ${LOG_FILE}"
fi
echo "========================================="
echo ""
echo "Pressione Ctrl+C para parar"
echo ""

# Loop de monitoramento
iteration=1
while true; do
    echo "=== Medição #${iteration} ==="
    get_memory_stats
    echo ""

    ((iteration++))
    sleep "$INTERVAL_SECONDS"
done
