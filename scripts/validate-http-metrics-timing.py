#!/usr/bin/env python3
"""
Valida consistência de medições de tempo em arquivos HTTP metrics.

Para cada registro, verifica se:
  duration_calculada = (endTime - startTime) em ms
  delta = |duration_registrada - duration_calculada|

Reporta inconsistências onde delta > 0.
"""

import csv
import sys
from datetime import datetime
from pathlib import Path
from typing import Dict, List, Tuple


def parse_iso_timestamp(ts_str: str) -> datetime:
    """Parse ISO 8601 timestamp com ou sem timezone."""
    # Remove aspas se presentes
    ts_str = ts_str.strip('"')

    # Python 3.7+ suporta fromisoformat, mas pode falhar com 'Z'
    # Substituir 'Z' por '+00:00'
    if ts_str.endswith('Z'):
        ts_str = ts_str[:-1] + '+00:00'

    # Truncar nanosegundos para microssegundos (Python suporta max 6 dígitos)
    # Formato: YYYY-MM-DDTHH:MM:SS.fffffffff+TZ
    # Precisamos reduzir .fffffffff (9 dígitos) para .ffffff (6 dígitos)
    import re
    # Pattern: captura frações de segundo com mais de 6 dígitos
    pattern = r'(\.\d{6})\d+'  # Captura 6 dígitos e descarta o resto
    ts_str = re.sub(pattern, r'\1', ts_str)

    return datetime.fromisoformat(ts_str)


def calculate_duration_ms(start_str: str, end_str: str) -> float:
    """Calcula duração em ms entre dois timestamps ISO 8601."""
    start_dt = parse_iso_timestamp(start_str)
    end_dt = parse_iso_timestamp(end_str)

    delta = end_dt - start_dt
    duration_ms = delta.total_seconds() * 1000

    return duration_ms


def validate_exp_robot_csv(file_path: Path) -> Tuple[int, int, List[Dict]]:
    """
    Valida exp-robot-http-requests.csv.

    Estrutura:
      - request_time: timestamp inicial
      - response_time: timestamp final
      - duration_ms: diferença registrada

    Returns:
        (total_records, invalid_count, invalid_records)
    """
    print(f"\n{'='*80}")
    print(f"Validando: {file_path.name}")
    print(f"{'='*80}")

    invalid_records = []
    total_records = 0

    with open(file_path, 'r', encoding='utf-8') as f:
        reader = csv.DictReader(f)

        for row in reader:
            total_records += 1

            # Extrair campos
            record_id = row.get('id', 'N/A')
            request_time = row.get('request_time', '')
            response_time = row.get('response_time', '')
            duration_registered = row.get('duration_ms', '')

            # Pular registros sem timestamps
            if not request_time or not response_time or not duration_registered:
                continue

            try:
                # Calcular duração real
                duration_calculated = calculate_duration_ms(request_time, response_time)
                duration_registered_float = float(duration_registered)

                # Calcular delta (arredondado para evitar erros de ponto flutuante)
                delta = abs(duration_registered_float - duration_calculated)

                # Threshold: 1ms de tolerância (devido a arredondamentos)
                if delta > 1.0:
                    invalid_records.append({
                        'id': record_id,
                        'request_time': request_time,
                        'response_time': response_time,
                        'duration_registered': duration_registered_float,
                        'duration_calculated': round(duration_calculated, 3),
                        'delta': round(delta, 3)
                    })

            except (ValueError, OverflowError) as e:
                print(f"Erro ao processar registro {record_id}: {e}")
                continue

    invalid_count = len(invalid_records)

    print(f"Total de registros: {total_records}")
    print(f"Registros inválidos: {invalid_count}")

    if invalid_count > 0:
        print(f"\n{'='*80}")
        print("INCONSISTÊNCIAS ENCONTRADAS:")
        print(f"{'='*80}")

        for i, rec in enumerate(invalid_records[:10], 1):  # Mostrar primeiros 10
            print(f"\n[{i}] ID: {rec['id']}")
            print(f"    request_time:        {rec['request_time']}")
            print(f"    response_time:       {rec['response_time']}")
            print(f"    duration_registered: {rec['duration_registered']} ms")
            print(f"    duration_calculated: {rec['duration_calculated']} ms")
            print(f"    DELTA:               {rec['delta']} ms ⚠️")

        if invalid_count > 10:
            print(f"\n... e mais {invalid_count - 10} registros inválidos.")
    else:
        print("✅ Todas as medições estão consistentes!")

    return total_records, invalid_count, invalid_records


def validate_service_csv(file_path: Path, service_name: str) -> Tuple[int, int, List[Dict]]:
    """
    Valida CSVs de serviços (maestro, persistence-crs, persistence-q).

    Estrutura:
      - startTime: timestamp inicial
      - endTime: timestamp final
      - durationMs: diferença registrada

    Returns:
        (total_records, invalid_count, invalid_records)
    """
    print(f"\n{'='*80}")
    print(f"Validando: {file_path.name} ({service_name})")
    print(f"{'='*80}")

    invalid_records = []
    total_records = 0

    with open(file_path, 'r', encoding='utf-8') as f:
        reader = csv.DictReader(f)

        for row in reader:
            total_records += 1

            # Extrair campos
            record_id = row.get('id', 'N/A')
            start_time = row.get('startTime', '')
            end_time = row.get('endTime', '')
            duration_registered = row.get('durationMs', '')

            # Pular registros sem timestamps
            if not start_time or not end_time or not duration_registered:
                continue

            try:
                # Calcular duração real
                duration_calculated = calculate_duration_ms(start_time, end_time)
                duration_registered_float = float(duration_registered)

                # Calcular delta (arredondado para evitar erros de ponto flutuante)
                delta = abs(duration_registered_float - duration_calculated)

                # Threshold: 1ms de tolerância
                if delta > 1.0:
                    invalid_records.append({
                        'id': record_id,
                        'start_time': start_time,
                        'end_time': end_time,
                        'duration_registered': duration_registered_float,
                        'duration_calculated': round(duration_calculated, 3),
                        'delta': round(delta, 3)
                    })

            except (ValueError, OverflowError) as e:
                print(f"Erro ao processar registro {record_id}: {e}")
                continue

    invalid_count = len(invalid_records)

    print(f"Total de registros: {total_records}")
    print(f"Registros inválidos: {invalid_count}")

    if invalid_count > 0:
        print(f"\n{'='*80}")
        print("INCONSISTÊNCIAS ENCONTRADAS:")
        print(f"{'='*80}")

        for i, rec in enumerate(invalid_records[:10], 1):  # Mostrar primeiros 10
            print(f"\n[{i}] ID: {rec['id']}")
            print(f"    start_time:          {rec['start_time']}")
            print(f"    end_time:            {rec['end_time']}")
            print(f"    duration_registered: {rec['duration_registered']} ms")
            print(f"    duration_calculated: {rec['duration_calculated']} ms")
            print(f"    DELTA:               {rec['delta']} ms ⚠️")

        if invalid_count > 10:
            print(f"\n... e mais {invalid_count - 10} registros inválidos.")
    else:
        print("✅ Todas as medições estão consistentes!")

    return total_records, invalid_count, invalid_records


def main():
    # Diretório dos arquivos
    metrics_dir = Path('/home/julio/Codes/YC/yc-platform-v3/exp-robot/results/cc66350a/http-metrics')

    if not metrics_dir.exists():
        print(f"❌ Diretório não encontrado: {metrics_dir}")
        sys.exit(1)

    # Arquivos a validar
    files_to_validate = [
        (metrics_dir / 'exp-robot-http-requests.csv', 'exp-robot', validate_exp_robot_csv),
        (metrics_dir / 'maestro-http-metrics.csv', 'maestro', validate_service_csv),
        (metrics_dir / 'persistence-crs-http-metrics.csv', 'persistence-crs', validate_service_csv),
        (metrics_dir / 'persistence-q-http-metrics.csv', 'persistence-q', validate_service_csv),
    ]

    # Estatísticas globais
    total_files = 0
    total_records_all = 0
    total_invalid_all = 0

    print("\n" + "="*80)
    print("VALIDAÇÃO DE MEDIÇÕES DE TEMPO - HTTP METRICS")
    print("="*80)

    # Validar cada arquivo
    for file_path, service_name, validator_func in files_to_validate:
        if not file_path.exists():
            print(f"\n⚠️  Arquivo não encontrado: {file_path.name}")
            continue

        total_files += 1

        if validator_func == validate_exp_robot_csv:
            total_records, invalid_count, _ = validator_func(file_path)
        else:
            total_records, invalid_count, _ = validator_func(file_path, service_name)

        total_records_all += total_records
        total_invalid_all += invalid_count

    # Resumo final
    print(f"\n{'='*80}")
    print("RESUMO GERAL")
    print(f"{'='*80}")
    print(f"Arquivos validados:       {total_files}")
    print(f"Total de registros:       {total_records_all}")
    print(f"Registros inválidos:      {total_invalid_all}")

    if total_invalid_all > 0:
        percentage = (total_invalid_all / total_records_all) * 100
        print(f"Taxa de inconsistência:   {percentage:.2f}%")
        print(f"\n❌ VALIDAÇÃO FALHOU - Inconsistências encontradas!")
        sys.exit(1)
    else:
        print(f"\n✅ VALIDAÇÃO PASSOU - Todas as medições estão consistentes!")
        sys.exit(0)


if __name__ == '__main__':
    main()
