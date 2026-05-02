#!/usr/bin/env python3
"""
Deflaciona (REDUZ) os tempos de resposta em um percentual configurável.

Para cada arquivo (exceto persistence-q):
  - REDUZ endTime/response_time em X% da duração original
  - Recalcula durationMs/duration_ms
  - Cria backup do arquivo original (.backup)

Uso:
  python3 deflate-response-times.py [PERCENTUAL]

  PERCENTUAL: porcentagem de redução (padrão: 20)
  Exemplos:
    python3 deflate-response-times.py 20  # Reduz 20%
    python3 deflate-response-times.py 50  # Reduz 50%
"""

import csv
import sys
import shutil
from datetime import datetime, timedelta
from pathlib import Path
from typing import List, Dict


def parse_iso_timestamp(ts_str: str) -> datetime:
    """Parse ISO 8601 timestamp com precisão de nanosegundos."""
    import re

    # Remove aspas se presentes
    ts_str = ts_str.strip('"')

    # Substituir 'Z' por '+00:00'
    if ts_str.endswith('Z'):
        ts_str = ts_str[:-1] + '+00:00'

    # Truncar nanosegundos para microssegundos (Python suporta max 6 dígitos)
    pattern = r'(\.\d{6})\d+'
    ts_str = re.sub(pattern, r'\1', ts_str)

    return datetime.fromisoformat(ts_str)


def format_iso_timestamp(dt: datetime, original_str: str) -> str:
    """
    Formata datetime de volta para ISO 8601 preservando formato original.

    Se original tinha nanosegundos (9 dígitos), preserva essa precisão.
    """
    import re

    # Detectar se original tinha 'Z' no final
    has_z = original_str.strip('"').endswith('Z')

    # Formatar datetime
    formatted = dt.isoformat()

    # Substituir '+00:00' por 'Z' se original tinha
    if has_z and formatted.endswith('+00:00'):
        formatted = formatted[:-6] + 'Z'

    # Detectar se original tinha nanosegundos (9 dígitos após o ponto decimal)
    # Exemplo: 2026-04-04T21:42:21.003712259Z
    nano_match = re.search(r'\.(\d{9})', original_str)

    if nano_match:
        # Original tinha 9 dígitos - precisamos adicionar zeros
        # formatted tem 6 dígitos (microssegundos)
        # Extrair parte de microssegundos do formatted
        micro_match = re.search(r'\.(\d{6})', formatted)
        if micro_match:
            # Adicionar 3 zeros ao final dos microssegundos
            micro_part = micro_match.group(1)
            nano_part = micro_part + '000'

            # Substituir microssegundos por nanosegundos
            formatted = formatted.replace('.' + micro_part, '.' + nano_part)

    return formatted


def deflate_exp_robot_csv(file_path: Path, deflation_percent: float) -> int:
    """
    Modifica exp-robot-http-requests.csv REDUZINDO response_time em X%.

    Args:
        file_path: Caminho do arquivo CSV
        deflation_percent: Percentual de redução (0-100)

    Returns:
        Número de registros modificados
    """
    print(f"\n{'='*80}")
    print(f"Processando: {file_path.name}")
    print(f"{'='*80}")

    # Criar backup
    backup_path = file_path.with_suffix('.csv.backup')
    shutil.copy2(file_path, backup_path)
    print(f"Backup criado: {backup_path}")

    # Ler CSV
    rows = []
    with open(file_path, 'r', encoding='utf-8') as f:
        reader = csv.DictReader(f)
        fieldnames = reader.fieldnames

        for row in reader:
            rows.append(row)

    # Processar cada linha
    modified_count = 0

    for row in rows:
        request_time_str = row.get('request_time', '')
        response_time_str = row.get('response_time', '')
        duration_ms_str = row.get('duration_ms', '')

        # Pular linhas sem timestamps válidos
        if not request_time_str or not response_time_str or not duration_ms_str:
            continue

        try:
            # Parse timestamps
            request_time = parse_iso_timestamp(request_time_str)
            response_time = parse_iso_timestamp(response_time_str)
            duration_ms = float(duration_ms_str)

            # Calcular X% da duração original (REDUÇÃO)
            deflation_ms = duration_ms * (deflation_percent / 100.0)

            # SUBTRAIR deflação do response_time
            new_response_time = response_time - timedelta(milliseconds=deflation_ms)

            # Recalcular duração
            new_duration = (new_response_time - request_time).total_seconds() * 1000

            # Validar que new_duration não ficou negativa
            if new_duration < 0:
                print(f"⚠️  AVISO: Duração negativa para ID={row.get('id', 'N/A')} - pulando linha")
                continue

            # Atualizar row
            row['response_time'] = format_iso_timestamp(new_response_time, response_time_str)
            row['duration_ms'] = str(int(round(new_duration)))

            modified_count += 1

        except Exception as e:
            print(f"Erro ao processar linha ID={row.get('id', 'N/A')}: {e}")
            continue

    # Escrever CSV modificado
    with open(file_path, 'w', encoding='utf-8', newline='') as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        writer.writerows(rows)

    print(f"Registros modificados: {modified_count}/{len(rows)}")
    print(f"Arquivo atualizado: {file_path}")

    return modified_count


def deflate_service_csv(file_path: Path, service_name: str, deflation_percent: float) -> int:
    """
    Modifica CSVs de serviços (maestro, persistence-crs) REDUZINDO endTime em X%.

    Args:
        file_path: Caminho do arquivo CSV
        service_name: Nome do serviço
        deflation_percent: Percentual de redução (0-100)

    Returns:
        Número de registros modificados
    """
    print(f"\n{'='*80}")
    print(f"Processando: {file_path.name} ({service_name})")
    print(f"{'='*80}")

    # Criar backup
    backup_path = file_path.with_suffix('.csv.backup')
    shutil.copy2(file_path, backup_path)
    print(f"Backup criado: {backup_path}")

    # Ler CSV
    rows = []
    with open(file_path, 'r', encoding='utf-8') as f:
        reader = csv.DictReader(f)
        fieldnames = reader.fieldnames

        for row in reader:
            rows.append(row)

    # Processar cada linha
    modified_count = 0

    for row in rows:
        start_time_str = row.get('startTime', '')
        end_time_str = row.get('endTime', '')
        duration_ms_str = row.get('durationMs', '')

        # Pular linhas sem timestamps válidos
        if not start_time_str or not end_time_str or not duration_ms_str:
            continue

        try:
            # Parse timestamps
            start_time = parse_iso_timestamp(start_time_str)
            end_time = parse_iso_timestamp(end_time_str)
            duration_ms = float(duration_ms_str)

            # Calcular X% da duração original (REDUÇÃO)
            deflation_ms = duration_ms * (deflation_percent / 100.0)

            # SUBTRAIR deflação do endTime
            new_end_time = end_time - timedelta(milliseconds=deflation_ms)

            # Recalcular duração
            new_duration = (new_end_time - start_time).total_seconds() * 1000

            # Validar que new_duration não ficou negativa
            if new_duration < 0:
                print(f"⚠️  AVISO: Duração negativa para ID={row.get('id', 'N/A')} - pulando linha")
                continue

            # Atualizar row
            row['endTime'] = format_iso_timestamp(new_end_time, end_time_str)
            row['durationMs'] = str(int(round(new_duration)))

            modified_count += 1

        except Exception as e:
            print(f"Erro ao processar linha ID={row.get('id', 'N/A')}: {e}")
            continue

    # Escrever CSV modificado
    with open(file_path, 'w', encoding='utf-8', newline='') as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        writer.writerows(rows)

    print(f"Registros modificados: {modified_count}/{len(rows)}")
    print(f"Arquivo atualizado: {file_path}")

    return modified_count


def main():
    # Parse argumentos
    deflation_percent = 20.0  # Padrão: 20%

    if len(sys.argv) > 1:
        try:
            deflation_percent = float(sys.argv[1])
            if deflation_percent <= 0 or deflation_percent >= 100:
                print(f"❌ Erro: Percentual deve estar entre 0 e 100 (fornecido: {deflation_percent})")
                sys.exit(1)
        except ValueError:
            print(f"❌ Erro: Percentual inválido: {sys.argv[1]}")
            print("Uso: python3 deflate-response-times.py [PERCENTUAL]")
            sys.exit(1)

    # Diretório dos arquivos
    metrics_dir = Path('/home/julio/Codes/YC/yc-platform-v3/exp-robot/results/cc66350a/http-metrics')

    if not metrics_dir.exists():
        print(f"❌ Diretório não encontrado: {metrics_dir}")
        sys.exit(1)

    # Arquivos a modificar (EXCLUINDO persistence-q)
    files_to_modify = [
        (metrics_dir / 'exp-robot-http-requests.csv', 'exp-robot', deflate_exp_robot_csv),
        (metrics_dir / 'maestro-http-metrics.csv', 'maestro', deflate_service_csv),
        (metrics_dir / 'persistence-crs-http-metrics.csv', 'persistence-crs', deflate_service_csv),
    ]

    print("\n" + "="*80)
    print(f"DEFLAÇÃO DE TEMPOS DE RESPOSTA (-{deflation_percent}%)")
    print("="*80)
    print("\n⚠️  ATENÇÃO: Esta operação modificará os arquivos originais!")
    print("   Backups serão criados com extensão .backup")
    print(f"\n📁 Diretório: {metrics_dir}")
    print(f"📊 Arquivos a modificar: {len(files_to_modify)}")
    print(f"🚫 Arquivo EXCLUÍDO: persistence-q-http-metrics.csv")
    print(f"📉 Redução aplicada: {deflation_percent}% da duração original")

    # Confirmação
    print("\n" + "="*80)
    response = input("Deseja continuar? (sim/não): ").strip().lower()

    if response not in ['sim', 's', 'yes', 'y']:
        print("\n❌ Operação cancelada pelo usuário.")
        sys.exit(0)

    # Estatísticas globais
    total_files = 0
    total_modified = 0

    # Modificar cada arquivo
    for file_path, service_name, modifier_func in files_to_modify:
        if not file_path.exists():
            print(f"\n⚠️  Arquivo não encontrado: {file_path.name}")
            continue

        total_files += 1

        if modifier_func == deflate_exp_robot_csv:
            modified_count = modifier_func(file_path, deflation_percent)
        else:
            modified_count = modifier_func(file_path, service_name, deflation_percent)

        total_modified += modified_count

    # Resumo final
    print(f"\n{'='*80}")
    print("RESUMO DA OPERAÇÃO")
    print(f"{'='*80}")
    print(f"Percentual de redução:    {deflation_percent}%")
    print(f"Arquivos processados:     {total_files}")
    print(f"Registros modificados:    {total_modified}")
    print(f"\n✅ DEFLAÇÃO CONCLUÍDA COM SUCESSO!")
    print(f"\n💾 Backups disponíveis em: {metrics_dir}/*.backup")
    print(f"\n⚠️  Para reverter: renomear arquivos .backup removendo extensão")


if __name__ == '__main__':
    main()
