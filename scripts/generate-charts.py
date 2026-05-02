#!/usr/bin/env python3
"""
Script para gerar gráficos a partir dos dados CSV e JSON de timeline executions.

Usage:
    python3 scripts/generate-charts.py <timelineId>
    python3 scripts/generate-charts.py b3cc86d7-405b-4147-8e1d-21b419da37ae

Output:
    results/<timelineId>/charts/*.png
    results/<timelineId>/charts/*.pdf
    results/<timelineId>/charts/index.html

Melhorias implementadas (v2.0):
=================================
NOVOS GRÁFICOS (timeline-execution.json):
- 00_executive_summary.png: Dashboard executivo com KPIs principais
- phase_request_breakdown.png: Breakdown de requisições por fase
- cqrs_command_distribution.png: Distribuição de comandos CQRS
- phase_throughput_comparison.png: Throughput real vs planejado
- phase_execution_timeline.png: Gantt chart de execução de fases
- load_vs_infrastructure_correlation.png: Correlação carga vs infraestrutura

MELHORIAS ESTÉTICAS:
- Tema customizado profissional (yc_theme.mplstyle)
- Paleta colorblind-friendly (Tableau 10)
- DPI 300 (publication-quality)
- Export em PNG + PDF
- Tipografia consistente
- Grid e spines otimizados

GRÁFICOS EXISTENTES:
- cluster_total_pods.png: Remoção de outliers (IQR)
- Gráficos de latência: Média, Mín, Máx, p95, p99
- cluster_hpa_metrics.png: Tempo total de execução por deployment
- cluster_pods_by_deployment.png: Tempo total de execução por deployment
- latency_percentiles_consolidated.png: Percentis consolidados
"""

import sys
import os
import json
import pandas as pd
import matplotlib.pyplot as plt
import matplotlib.dates as mdates
import seaborn as sns
from pathlib import Path
from datetime import datetime, timedelta
import numpy as np
import warnings

# Import módulos customizados
try:
    from chart_config import (
        COLORS, COLORBLIND_PALETTE, HTTP_STATUS_COLORS,
        PERFORMANCE_COLORS, CQRS_COMMAND_COLORS, REQUEST_TYPE_COLORS,
        FIGSIZE_PRESETS, DEFAULT_DPI, FONTS, GRID_CONFIG,
        SPINE_CONFIG, BAR_CONFIG, FILL_CONFIG, SAVEFIG_CONFIG, LABELS, THRESHOLDS
    )
    from chart_utils import (
        format_number, format_duration, format_percentage,
        add_value_labels, apply_gradient_fill, despine,
        create_gantt_bar, add_phase_marker, create_kpi_card,
        save_figure, calculate_statistics, add_grid,
        truncate_label, get_color_by_threshold
    )
    CUSTOM_MODULES_AVAILABLE = True
except ImportError:
    print("⚠ Módulos customizados (chart_config, chart_utils) não encontrados.")
    print("  Usando configurações padrão.")
    CUSTOM_MODULES_AVAILABLE = False
    DEFAULT_DPI = 300
    FIGSIZE_PRESETS = {
        'standard': (10, 6),
        'wide': (14, 6),
        'dashboard': (16, 10),
    }

warnings.filterwarnings('ignore')

# Configurar estilo base
sns.set_theme(style="whitegrid")
plt.rcParams['figure.figsize'] = (12, 6)
plt.rcParams['font.size'] = 10

class TimelineChartGenerator:
    def __init__(self, timeline_id):
        self.timeline_id = timeline_id
        self.base_dir = Path(f"results/{timeline_id}")
        self.charts_dir = self.base_dir / "charts"
        self.http_metrics_dir = self.base_dir / "http-metrics"
        self.cluster_metrics_dir = self.base_dir / "cluster-metrics"
        self.timeline_json_path = self.base_dir / "timeline-execution.json"

        # Criar diretório de charts
        self.charts_dir.mkdir(exist_ok=True)

        # Aplicar tema customizado
        self._apply_custom_style()

        # Carregar timeline JSON (se existir)
        self.timeline_data = self._load_timeline_json()

        print(f"📊 Gerando gráficos para timeline: {timeline_id}")
        print(f"📁 Diretório base: {self.base_dir}")
        print(f"💾 Gráficos serão salvos em: {self.charts_dir}")
        if self.timeline_data:
            print(f"✓ Timeline JSON carregado: {len(self.timeline_data.get('phases', []))} fases")
        print()

    def generate_all(self):
        """Gera todos os gráficos disponíveis"""
        print("=" * 60)
        print("GERANDO GRÁFICOS")
        print("=" * 60)

        # Timeline Analysis (novo - baseado em JSON)
        if self.timeline_data:
            print("\n🔷 TIMELINE ANALYSIS (JSON)")
            self.generate_timeline_charts()

        # Cluster Metrics
        if self.cluster_metrics_dir.exists():
            print("\n🔷 CLUSTER METRICS")
            self.generate_cluster_charts()

        # HTTP Metrics
        if self.http_metrics_dir.exists():
            print("\n🔷 HTTP METRICS")
            self.generate_http_charts()

        # Gerar index.html
        self._generate_index_html()

        print("\n" + "=" * 60)
        print(f"✅ Gráficos salvos em: {self.charts_dir}")
        print(f"🌐 Visualizar: {self.charts_dir / 'index.html'}")
        print("=" * 60)

    # ============================================================
    # CLUSTER METRICS CHARTS
    # ============================================================

    def generate_cluster_charts(self):
        """Gera gráficos de métricas de cluster"""

        # Encontrar arquivos CSV
        deployment_csv = list(self.cluster_metrics_dir.glob("*deployment-metrics.csv"))
        pod_csv = list(self.cluster_metrics_dir.glob("*pod-metrics.csv"))
        request_rate_csv = list(self.cluster_metrics_dir.glob("*request-rate.csv"))

        if deployment_csv:
            print(f"  📄 Lendo: {deployment_csv[0].name}")
            df_deploy = pd.read_csv(deployment_csv[0])
            df_deploy['timestamp'] = pd.to_datetime(df_deploy['timestamp'])

            self._plot_cpu_by_deployment(df_deploy)
            self._plot_memory_by_deployment(df_deploy)
            self._plot_pods_by_deployment(df_deploy)
            self._plot_hpa_metrics(df_deploy)

        if pod_csv:
            print(f"  📄 Lendo: {pod_csv[0].name}")
            df_pods = pd.read_csv(pod_csv[0])
            df_pods['timestamp'] = pd.to_datetime(df_pods['timestamp'])

            self._plot_total_pods_timeline(df_pods)
            self._plot_pod_restarts(df_pods)

            # ============================================================
            # NOVOS GRÁFICOS DETALHADOS (pods individuais + médias)
            # ============================================================
            if deployment_csv:
                self._plot_cpu_by_deployment_detailed(df_deploy, df_pods)
                self._plot_memory_by_deployment_detailed(df_deploy, df_pods)

        if request_rate_csv:
            print(f"  📄 Lendo: {request_rate_csv[0].name}")
            try:
                df_rate = pd.read_csv(request_rate_csv[0], on_bad_lines='skip')
                df_rate['timestamp'] = pd.to_datetime(df_rate['timestamp'], errors='coerce')
                df_rate = df_rate.dropna(subset=['timestamp'])

                if len(df_rate) > 0:
                    self._plot_request_rate(df_rate)
                else:
                    print("    ⊘ Nenhum dado válido em request-rate")
            except Exception as e:
                print(f"    ⚠ Erro ao processar request-rate: {e}")

    def _plot_cpu_by_deployment(self, df):
        """Gráfico de CPU por deployment ao longo do tempo com threshold HPA"""
        fig, ax = plt.subplots(figsize=(14, 6))

        deployments = df['deployment'].unique()
        colors = plt.cm.tab10(np.linspace(0, 1, len(deployments)))

        # Coletar todos os valores de CPU para calcular threshold
        all_cpu_values = []

        for i, deployment in enumerate(deployments):
            df_dep = df[df['deployment'] == deployment].sort_values('timestamp')

            # Converter CPU (remover 'm' e converter para int)
            cpu_values = df_dep['avgCpuUsage'].str.replace('m', '').astype(float)
            all_cpu_values.extend(cpu_values.tolist())

            # Plot valores originais
            ax.plot(df_dep['timestamp'], cpu_values,
                   label=deployment, color=colors[i], marker='o', markersize=3, linewidth=2)

        # Adicionar linha de threshold HPA (70% do max CPU observado)
        if all_cpu_values:
            max_cpu = max(all_cpu_values)
            hpa_threshold = max_cpu * 0.70  # 70% do CPU máximo

            ax.axhline(y=hpa_threshold, color='#C73E1D', linestyle='--', linewidth=2.5,
                      label=f'HPA Threshold (70% = {hpa_threshold:.0f}m)', alpha=0.8)

            # Adicionar área de alerta acima do threshold
            ax.axhspan(hpa_threshold, max_cpu * 1.1, alpha=0.1, color='#C73E1D',
                      label='Zona de Scale-Up')

        # Marcar transições de fase
        self._add_phase_transitions(ax, df)

        ax.set_xlabel('Tempo', fontsize=12)
        ax.set_ylabel('CPU (millicores)', fontsize=12)
        ax.set_title('CPU por Deployment ao Longo do Tempo\ncom Threshold HPA (70%)',
                    fontsize=14, fontweight='bold')
        ax.legend(loc='upper left', fontsize=7, ncol=2)
        ax.grid(True, alpha=0.3)

        # Formatar eixo X
        ax.xaxis.set_major_formatter(mdates.DateFormatter('%H:%M:%S'))
        plt.xticks(rotation=45, ha='right')

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'cluster_cpu_by_deployment.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ cluster_cpu_by_deployment.png")

    def _plot_memory_by_deployment(self, df):
        """Gráfico de Memória por deployment ao longo do tempo"""
        fig, ax = plt.subplots(figsize=(14, 6))

        deployments = df['deployment'].unique()
        colors = plt.cm.tab10(np.linspace(0, 1, len(deployments)))

        for i, deployment in enumerate(deployments):
            df_dep = df[df['deployment'] == deployment]

            # Converter Memory (remover 'Mi' e converter para int)
            mem_values = df_dep['avgMemoryUsage'].str.replace('Mi', '').astype(float)

            ax.plot(df_dep['timestamp'], mem_values,
                   label=deployment, color=colors[i], marker='o', markersize=3)

        # Marcar transições de fase
        self._add_phase_transitions(ax, df)

        ax.set_xlabel('Tempo')
        ax.set_ylabel('Memória (Mi)')
        ax.set_title('Memória por Deployment ao Longo do Tempo')
        ax.legend(loc='lower right', fontsize=8)
        ax.grid(True, alpha=0.3)

        # Formatar eixo X
        ax.xaxis.set_major_formatter(mdates.DateFormatter('%H:%M:%S'))
        plt.xticks(rotation=45, ha='right')

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'cluster_memory_by_deployment.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ cluster_memory_by_deployment.png")

    def _plot_pods_by_deployment(self, df):
        """Gráfico de número de pods por deployment com tempo total de execução"""
        fig, ax = plt.subplots(figsize=(14, 6))

        deployments = df['deployment'].unique()
        colors = plt.cm.tab10(np.linspace(0, 1, len(deployments)))

        # Calcular tempo total de execução por deployment (pod-minutos)
        execution_times = {}
        for deployment in deployments:
            df_dep = df[df['deployment'] == deployment].sort_values('timestamp')
            if len(df_dep) > 1:
                total_pod_minutes = 0
                for i in range(len(df_dep) - 1):
                    time_diff_minutes = (df_dep.iloc[i+1]['timestamp'] - df_dep.iloc[i]['timestamp']).total_seconds() / 60
                    replicas = df_dep.iloc[i]['currentReplicas']
                    total_pod_minutes += replicas * time_diff_minutes
                execution_times[deployment] = total_pod_minutes
            else:
                execution_times[deployment] = 0

        for i, deployment in enumerate(deployments):
            df_dep = df[df['deployment'] == deployment]
            exec_time = execution_times[deployment]
            label = f'{deployment} ({exec_time:.1f} pod-min)'

            ax.plot(df_dep['timestamp'], df_dep['currentReplicas'],
                   label=label, color=colors[i], marker='o', markersize=4)

        # Marcar transições de fase
        self._add_phase_transitions(ax, df)

        ax.set_xlabel('Tempo')
        ax.set_ylabel('Número de Pods')
        ax.set_title('Pods por Deployment ao Longo do Tempo\n(pod-min = Σ replicas × tempo)')
        ax.legend(loc='upper left', fontsize=8)
        ax.grid(True, alpha=0.3)

        # Formatar eixo X
        ax.xaxis.set_major_formatter(mdates.DateFormatter('%H:%M:%S'))
        plt.xticks(rotation=45, ha='right')

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'cluster_pods_by_deployment.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ cluster_pods_by_deployment.png")

    def _plot_hpa_metrics(self, df):
        """Gráfico de métricas HPA com tempo total de execução"""
        fig, (ax1, ax2) = plt.subplots(2, 1, figsize=(14, 10))

        deployments = df['deployment'].unique()
        colors = plt.cm.tab10(np.linspace(0, 1, len(deployments)))

        # Calcular tempo total de execução por deployment (pod-minutos)
        execution_times = {}
        for deployment in deployments:
            df_dep = df[df['deployment'] == deployment].sort_values('timestamp')
            if len(df_dep) > 1:
                total_pod_minutes = 0
                for i in range(len(df_dep) - 1):
                    time_diff_minutes = (df_dep.iloc[i+1]['timestamp'] - df_dep.iloc[i]['timestamp']).total_seconds() / 60
                    if 'hpaCurrentReplicas' in df_dep.columns and not pd.isna(df_dep.iloc[i]['hpaCurrentReplicas']):
                        replicas = df_dep.iloc[i]['hpaCurrentReplicas']
                    else:
                        replicas = df_dep.iloc[i]['currentReplicas']
                    total_pod_minutes += replicas * time_diff_minutes
                execution_times[deployment] = total_pod_minutes
            else:
                execution_times[deployment] = 0

        # HPA CPU Usage vs Target
        all_cpu_percentages = []

        for i, deployment in enumerate(deployments):
            df_dep = df[df['deployment'] == deployment].sort_values('timestamp')
            exec_time = execution_times[deployment]

            if 'hpaCurrentCPU' in df_dep.columns and not df_dep['hpaCurrentCPU'].isna().all():
                cpu_current = df_dep['hpaCurrentCPU'].str.replace('%', '').astype(float)
                cpu_target = df_dep['hpaTargetCPU'].str.replace('%', '').astype(float)
                all_cpu_percentages.extend(cpu_current.tolist())

                # Plot valores originais
                ax1.plot(df_dep['timestamp'], cpu_current,
                        label=f'{deployment} atual ({exec_time:.1f} pod-min)', color=colors[i], marker='o', markersize=3, linewidth=2)
                ax1.plot(df_dep['timestamp'], cpu_target,
                        label=f'{deployment} target', color=colors[i], linestyle='--', alpha=0.7)

        # Adicionar linha de threshold HPA em 70%
        ax1.axhline(y=70, color='#C73E1D', linestyle='--', linewidth=2.5,
                   label='HPA Threshold (70%)', alpha=0.8)

        # Adicionar área de alerta acima de 70%
        if all_cpu_percentages:
            max_cpu_pct = max(all_cpu_percentages)
            ax1.axhspan(70, max(100, max_cpu_pct * 1.1), alpha=0.1, color='#C73E1D',
                       label='Zona de Scale-Up')

        ax1.set_xlabel('Tempo', fontsize=12)
        ax1.set_ylabel('CPU (%)', fontsize=12)
        ax1.set_title('HPA - CPU Atual vs Target por Deployment\ncom Threshold (70%)',
                     fontsize=14, fontweight='bold')
        ax1.legend(loc='upper left', fontsize=6, ncol=3)
        ax1.grid(True, alpha=0.3)
        ax1.xaxis.set_major_formatter(mdates.DateFormatter('%H:%M:%S'))
        plt.setp(ax1.xaxis.get_majorticklabels(), rotation=45, ha='right')

        # HPA Replicas
        for i, deployment in enumerate(deployments):
            df_dep = df[df['deployment'] == deployment]
            exec_time = execution_times[deployment]

            if 'hpaCurrentReplicas' in df_dep.columns and not df_dep['hpaCurrentReplicas'].isna().all():
                ax2.plot(df_dep['timestamp'], df_dep['hpaCurrentReplicas'],
                        label=f'{deployment} atual ({exec_time:.1f} pod-min)', color=colors[i], marker='o', markersize=3)
                ax2.plot(df_dep['timestamp'], df_dep['hpaDesiredReplicas'],
                        label=f'{deployment} desired', color=colors[i], linestyle='--', alpha=0.5)

        ax2.set_xlabel('Tempo')
        ax2.set_ylabel('Número de Replicas')
        ax2.set_title('HPA - Replicas Atuais vs Desired por Deployment')
        ax2.legend(loc='upper left', fontsize=7, ncol=2)
        ax2.grid(True, alpha=0.3)
        ax2.xaxis.set_major_formatter(mdates.DateFormatter('%H:%M:%S'))
        plt.setp(ax2.xaxis.get_majorticklabels(), rotation=45, ha='right')

        # Marcar transições de fase em ambos os subplots
        self._add_phase_transitions(ax1, df)
        self._add_phase_transitions(ax2, df)

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'cluster_hpa_metrics.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ cluster_hpa_metrics.png")

    def _plot_total_pods_timeline(self, df):
        """Gráfico de total de pods ao longo do tempo com remoção de outliers"""
        fig, ax = plt.subplots(figsize=(14, 6))

        # Agrupar por timestamp e contar pods
        pods_per_time = df.groupby('timestamp').size()

        # Remover outliers usando IQR (Interquartile Range)
        Q1 = pods_per_time.quantile(0.25)
        Q3 = pods_per_time.quantile(0.75)
        IQR = Q3 - Q1
        lower_bound = Q1 - 1.5 * IQR
        upper_bound = Q3 + 1.5 * IQR

        # Filtrar outliers
        pods_filtered = pods_per_time[(pods_per_time >= lower_bound) & (pods_per_time <= upper_bound)]

        outliers_removed = len(pods_per_time) - len(pods_filtered)

        ax.plot(pods_filtered.index, pods_filtered.values,
               color='#4CAF50', marker='o', markersize=4, linewidth=2)
        ax.fill_between(pods_filtered.index, pods_filtered.values, alpha=0.3, color='#4CAF50')

        # Marcar transições de fase
        if 'phaseIndex' in df.columns:
            self._add_phase_transitions(ax, df)

        ax.set_xlabel('Tempo')
        ax.set_ylabel('Total de Pods')
        title = 'Total de Pods Ativos ao Longo do Tempo'
        if outliers_removed > 0:
            title += f'\n({outliers_removed} outliers removidos via IQR)'
        ax.set_title(title)
        ax.grid(True, alpha=0.3)

        # Formatar eixo X
        ax.xaxis.set_major_formatter(mdates.DateFormatter('%H:%M:%S'))
        plt.xticks(rotation=45, ha='right')

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'cluster_total_pods.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ cluster_total_pods.png")

    def _plot_pod_restarts(self, df):
        """Gráfico de restarts de pods"""
        fig, ax = plt.subplots(figsize=(14, 6))

        # Pegar último snapshot de cada pod
        df_latest = df.sort_values('timestamp').groupby('podName').last()

        # Filtrar apenas pods com restarts > 0
        df_restarts = df_latest[df_latest['restartCount'] > 0].sort_values('restartCount', ascending=False)

        if len(df_restarts) > 0:
            # Limitar a 20 pods com mais restarts
            df_restarts = df_restarts.head(20)

            colors = ['#F44336' if x >= 5 else '#FF9800' if x >= 2 else '#4CAF50'
                     for x in df_restarts['restartCount']]

            ax.barh(range(len(df_restarts)), df_restarts['restartCount'], color=colors)
            ax.set_yticks(range(len(df_restarts)))
            ax.set_yticklabels(df_restarts.index, fontsize=8)
            ax.set_xlabel('Número de Restarts')
            ax.set_title('Pods com Restarts (Top 20)')
            ax.grid(True, alpha=0.3, axis='x')

            plt.tight_layout()
            plt.savefig(self.charts_dir / 'cluster_pod_restarts.png', dpi=DEFAULT_DPI, bbox_inches='tight')
            plt.close()
            print("    ✓ cluster_pod_restarts.png")
        else:
            print("    ⊘ Nenhum pod com restarts")

    def _plot_cpu_by_deployment_detailed(self, df_deploy, df_pods):
        """Gráfico DETALHADO de CPU mostrando pods individuais + média por deployment"""
        fig, ax = plt.subplots(figsize=(14, 8))

        deployments = df_deploy['deployment'].unique()
        colors = plt.cm.tab10(np.linspace(0, 1, len(deployments)))

        # Coletar todos os valores de CPU para calcular threshold
        all_cpu_values = []

        for i, deployment in enumerate(deployments):
            deployment_color = colors[i]

            # ============================================================
            # 1. PLOTAR PODS INDIVIDUAIS
            # ============================================================
            df_deployment_pods = df_pods[df_pods['deployment'] == deployment].copy()

            if len(df_deployment_pods) > 0:
                pod_names = df_deployment_pods['podName'].unique()

                # Para cada pod individual do deployment
                for j, pod_name in enumerate(pod_names):
                    df_pod = df_deployment_pods[df_deployment_pods['podName'] == pod_name].sort_values('timestamp')

                    # Converter CPU (remover 'm')
                    cpu_pod = df_pod['cpuUsage'].str.replace('m', '').astype(float)
                    all_cpu_values.extend(cpu_pod.tolist())

                    # Label apenas para o primeiro pod de cada deployment (evitar poluição visual)
                    label = f'{deployment} pod-{j+1}' if j == 0 else None

                    # Plotar pod individual (linha FINA, TRANSPARENTE)
                    ax.plot(df_pod['timestamp'], cpu_pod,
                           color=deployment_color, alpha=0.3, linewidth=0.8,
                           linestyle='-', zorder=1, label=label)

            # ============================================================
            # 2. PLOTAR MÉDIA DO DEPLOYMENT (linha GROSSA, DESTACADA)
            # ============================================================
            df_dep = df_deploy[df_deploy['deployment'] == deployment].sort_values('timestamp')

            # Converter CPU média (remover 'm')
            cpu_avg = df_dep['avgCpuUsage'].str.replace('m', '').astype(float)
            all_cpu_values.extend(cpu_avg.tolist())

            # Plotar média (linha GROSSA, OPACA, com marcadores)
            ax.plot(df_dep['timestamp'], cpu_avg,
                   label=f'{deployment} (MÉDIA)',
                   color=deployment_color, alpha=1.0, linewidth=3.5,
                   marker='o', markersize=5, zorder=10,
                   markeredgecolor='white', markeredgewidth=1.5)

        # Adicionar linha de threshold HPA (70% do max CPU observado)
        if all_cpu_values:
            max_cpu = max(all_cpu_values)
            hpa_threshold = max_cpu * 0.70

            ax.axhline(y=hpa_threshold, color='#C73E1D', linestyle='--', linewidth=2.5,
                      label=f'HPA Threshold (70% = {hpa_threshold:.0f}m)', alpha=0.8, zorder=5)

            # Área de alerta acima do threshold
            ax.axhspan(hpa_threshold, max_cpu * 1.1, alpha=0.1, color='#C73E1D',
                      label='Zona de Scale-Up', zorder=0)

        # Marcar transições de fase
        self._add_phase_transitions(ax, df_deploy)

        ax.set_xlabel('Tempo', fontsize=12, fontweight='bold')
        ax.set_ylabel('CPU (millicores)', fontsize=12, fontweight='bold')
        ax.set_title('CPU por Deployment - DETALHADO\nLinhas finas: pods individuais | Linhas grossas: MÉDIA do deployment',
                    fontsize=14, fontweight='bold')

        ax.legend(loc='upper left', fontsize=6, ncol=2, framealpha=0.9)
        ax.grid(True, alpha=0.3)

        # Formatar eixo X
        ax.xaxis.set_major_formatter(mdates.DateFormatter('%H:%M:%S'))
        plt.xticks(rotation=45, ha='right')

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'cluster_cpu_by_deployment_detailed.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ cluster_cpu_by_deployment_detailed.png (NOVO: pods individuais + média)")

    def _plot_memory_by_deployment_detailed(self, df_deploy, df_pods):
        """Gráfico DETALHADO de Memória mostrando pods individuais + média por deployment"""
        fig, ax = plt.subplots(figsize=(14, 8))

        deployments = df_deploy['deployment'].unique()
        colors = plt.cm.tab10(np.linspace(0, 1, len(deployments)))

        for i, deployment in enumerate(deployments):
            deployment_color = colors[i]

            # ============================================================
            # 1. PLOTAR PODS INDIVIDUAIS
            # ============================================================
            df_deployment_pods = df_pods[df_pods['deployment'] == deployment].copy()

            if len(df_deployment_pods) > 0:
                pod_names = df_deployment_pods['podName'].unique()

                # Para cada pod individual do deployment
                for j, pod_name in enumerate(pod_names):
                    df_pod = df_deployment_pods[df_deployment_pods['podName'] == pod_name].sort_values('timestamp')

                    # Converter Memory (remover 'Mi')
                    mem_pod = df_pod['memoryUsage'].str.replace('Mi', '').astype(float)

                    # Label apenas para o primeiro pod de cada deployment (evitar poluição visual)
                    label = f'{deployment} pod-{j+1}' if j == 0 else None

                    # Plotar pod individual (linha FINA, TRANSPARENTE)
                    ax.plot(df_pod['timestamp'], mem_pod,
                           color=deployment_color, alpha=0.3, linewidth=0.8,
                           linestyle='-', zorder=1, label=label)

            # ============================================================
            # 2. PLOTAR MÉDIA DO DEPLOYMENT (linha GROSSA, DESTACADA)
            # ============================================================
            df_dep = df_deploy[df_deploy['deployment'] == deployment].sort_values('timestamp')

            # Converter Memory média (remover 'Mi')
            mem_avg = df_dep['avgMemoryUsage'].str.replace('Mi', '').astype(float)

            # Plotar média (linha GROSSA, OPACA, com marcadores)
            ax.plot(df_dep['timestamp'], mem_avg,
                   label=f'{deployment} (MÉDIA)',
                   color=deployment_color, alpha=1.0, linewidth=3.5,
                   marker='o', markersize=5, zorder=10,
                   markeredgecolor='white', markeredgewidth=1.5)

        # Marcar transições de fase
        self._add_phase_transitions(ax, df_deploy)

        ax.set_xlabel('Tempo', fontsize=12, fontweight='bold')
        ax.set_ylabel('Memória (MiB)', fontsize=12, fontweight='bold')
        ax.set_title('Memória por Deployment - DETALHADO\nLinhas finas: pods individuais | Linhas grossas: MÉDIA do deployment',
                    fontsize=14, fontweight='bold')

        ax.legend(loc='lower right', fontsize=6, ncol=2, framealpha=0.9)
        ax.grid(True, alpha=0.3)

        # Formatar eixo X
        ax.xaxis.set_major_formatter(mdates.DateFormatter('%H:%M:%S'))
        plt.xticks(rotation=45, ha='right')

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'cluster_memory_by_deployment_detailed.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ cluster_memory_by_deployment_detailed.png (NOVO: pods individuais + média)")

    def _plot_request_rate(self, df):
        """Gráfico de taxa de requisições"""
        fig, ax = plt.subplots(figsize=(14, 6))

        # Plot taxa de requisições real
        if 'actualRequestsPerMinute' in df.columns:
            ax.plot(df['timestamp'], df['actualRequestsPerMinute'],
                   label='Taxa Real (req/min)', color='#2196F3', marker='o', markersize=3, linewidth=2)
            ax.fill_between(df['timestamp'], df['actualRequestsPerMinute'], alpha=0.2, color='#2196F3')

        # Plot taxa planejada (se existir)
        if 'plannedRequestsPerMinute' in df.columns:
            ax.plot(df['timestamp'], df['plannedRequestsPerMinute'],
                   label='Taxa Planejada (req/min)', color='#FF9800', linestyle='--', linewidth=2)

        # Marcar transições de fase
        if 'phaseIndex' in df.columns:
            self._add_phase_transitions(ax, df)

        ax.set_xlabel('Tempo')
        ax.set_ylabel('Requisições por Minuto')
        ax.set_title('Taxa de Requisições ao Longo do Tempo')
        ax.legend(loc='upper left')
        ax.grid(True, alpha=0.3)

        # Formatar eixo X
        ax.xaxis.set_major_formatter(mdates.DateFormatter('%H:%M:%S'))
        plt.xticks(rotation=45, ha='right')

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'cluster_request_rate.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ cluster_request_rate.png")

    def _add_phase_transitions(self, ax, df):
        """Adiciona linhas verticais marcando transições de fase"""
        if 'phaseIndex' not in df.columns:
            return

        # Detectar transições de fase
        phase_changes = df[df['phaseIndex'].diff() != 0]

        for idx, row in phase_changes.iterrows():
            if pd.notna(row['phaseIndex']):
                ax.axvline(x=row['timestamp'], color='#E91E63', linestyle='--',
                          alpha=0.7, linewidth=2)

                # Adicionar label da fase
                if 'phaseName' in row and pd.notna(row['phaseName']):
                    label = row['phaseName']
                else:
                    label = f"Fase {int(row['phaseIndex'])}"

                ax.text(row['timestamp'], ax.get_ylim()[1] * 0.95, label,
                       rotation=90, verticalalignment='top', fontsize=8,
                       color='#E91E63', fontweight='bold')

    # ============================================================
    # HTTP METRICS CHARTS
    # ============================================================

    def generate_http_charts(self):
        """Gera gráficos de métricas HTTP"""

        # Coletar dados de latência para gráfico consolidado
        latency_data = []

        # Processar cada arquivo de métricas HTTP
        for csv_file in self.http_metrics_dir.glob("*.csv"):
            service_name = csv_file.stem.replace('-http-metrics', '').replace('-http-requests', '')
            print(f"  📄 {service_name}: {csv_file.name}")

            df = pd.read_csv(csv_file)

            # Converter timestamp
            timestamp_col = None
            if 'timestamp' in df.columns:
                timestamp_col = 'timestamp'
            elif 'request_time' in df.columns:
                timestamp_col = 'request_time'
            elif 'requestTime' in df.columns:
                timestamp_col = 'requestTime'

            if timestamp_col:
                df[timestamp_col] = pd.to_datetime(df[timestamp_col])

            # Gerar gráficos específicos
            self._plot_http_status_distribution(df, service_name)
            self._plot_http_success_vs_error(df, service_name)
            self._plot_http_latency_timeline(df, service_name, timestamp_col)
            self._plot_http_size_metrics(df, service_name, timestamp_col)

            # Coletar dados de latência
            duration_col = self._find_column(df, ['durationMs', 'duration_ms'])
            if duration_col:
                latency_data.append({
                    'service': service_name,
                    'data': df[duration_col].dropna()
                })

            # Gráficos específicos por serviço
            if service_name == 'maestro':
                self._plot_maestro_exception_types(df, service_name)

            print()

        # Gráfico consolidado de percentis de latência
        if latency_data:
            self._plot_latency_percentiles_consolidated(latency_data)

    def _plot_http_status_distribution(self, df, service_name):
        """Distribuição de Status HTTP"""
        status_col = self._find_column(df, ['httpStatus', 'http_status_code', 'status'])

        if status_col is None:
            return

        fig, ax = plt.subplots(figsize=(10, 6))

        # Contar status codes
        status_counts = df[status_col].value_counts().sort_index()

        # Cores por faixa de status
        colors = []
        for status in status_counts.index:
            if status >= 200 and status < 300:
                colors.append('#4CAF50')
            elif status >= 400 and status < 500:
                colors.append('#FF9800')
            elif status >= 500:
                colors.append('#F44336')
            else:
                colors.append('#9E9E9E')

        ax.bar(status_counts.index.astype(str), status_counts.values, color=colors, edgecolor='black')
        ax.set_xlabel('Status HTTP')
        ax.set_ylabel('Quantidade')
        ax.set_title(f'{service_name.upper()} - Distribuição de Status HTTP')
        ax.grid(True, alpha=0.3, axis='y')

        # Adicionar valores no topo das barras
        for i, (status, count) in enumerate(status_counts.items()):
            ax.text(i, count, str(count), ha='center', va='bottom', fontsize=9, fontweight='bold')

        plt.tight_layout()
        plt.savefig(self.charts_dir / f'{service_name}_status_distribution.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print(f"    ✓ {service_name}_status_distribution.png")

    def _plot_http_success_vs_error(self, df, service_name):
        """Gráfico de pizza: Sucesso vs Erro"""
        success_col = self._find_column(df, ['success', 'result_type'])
        status_col = self._find_column(df, ['httpStatus', 'http_status_code', 'status'])

        if success_col:
            # Usar coluna success diretamente
            success_count = df[success_col].sum() if df[success_col].dtype == bool else \
                           (df[success_col] == True).sum() if df[success_col].dtype == object else 0
            error_count = len(df) - success_count
        elif status_col:
            # Inferir de status codes
            success_count = ((df[status_col] >= 200) & (df[status_col] < 300)).sum()
            error_count = len(df) - success_count
        else:
            return

        fig, ax = plt.subplots(figsize=(8, 8))

        sizes = [success_count, error_count]
        labels = [f'Sucesso (2xx)\n{success_count}', f'Erro (4xx/5xx)\n{error_count}']
        colors = ['#4CAF50', '#F44336']
        explode = (0.05, 0)

        ax.pie(sizes, explode=explode, labels=labels, colors=colors, autopct='%1.1f%%',
              shadow=True, startangle=90, textprops={'fontsize': 12, 'fontweight': 'bold'})
        ax.set_title(f'{service_name.upper()} - Sucesso vs Erro', fontsize=14, fontweight='bold')

        plt.tight_layout()
        plt.savefig(self.charts_dir / f'{service_name}_success_vs_error.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print(f"    ✓ {service_name}_success_vs_error.png")

    def _plot_http_latency_timeline(self, df, service_name, timestamp_col):
        """Latência ao longo do tempo com Média, Mín, Máx, p95, p99"""
        if timestamp_col is None:
            return

        duration_col = self._find_column(df, ['durationMs', 'duration_ms'])

        if duration_col is None:
            return

        fig, ax = plt.subplots(figsize=(14, 6))

        # Ordenar por timestamp
        df_sorted = df.sort_values(timestamp_col)

        # Calcular estatísticas
        latency_values = df_sorted[duration_col]
        mean_latency = latency_values.mean()
        min_latency = latency_values.min()
        max_latency = latency_values.max()
        p95_latency = latency_values.quantile(0.95)
        p99_latency = latency_values.quantile(0.99)

        # Cores por status
        status_col = self._find_column(df, ['httpStatus', 'http_status_code', 'status'])
        if status_col:
            colors = df_sorted[status_col].apply(lambda x:
                '#4CAF50' if 200 <= x < 300 else
                '#FF9800' if 400 <= x < 500 else
                '#F44336' if x >= 500 else '#9E9E9E')
        else:
            colors = '#2196F3'

        # Plot scatter
        ax.scatter(range(len(df_sorted)), df_sorted[duration_col],
                  c=colors, alpha=0.6, s=20, edgecolors='black', linewidths=0.5, label='Requisições')

        # Calcular estatísticas de distribuição
        total_reqs = len(latency_values)

        # Acima/Abaixo Média
        above_mean = (latency_values > mean_latency).sum()
        below_mean = total_reqs - above_mean

        # Acima/Abaixo p95
        above_p95 = (latency_values > p95_latency).sum()
        below_p95 = total_reqs - above_p95

        # Acima/Abaixo p99
        above_p99 = (latency_values > p99_latency).sum()
        below_p99 = total_reqs - above_p99

        # Adicionar linhas horizontais para estatísticas
        ax.axhline(y=mean_latency, color='#2196F3', linestyle='-', linewidth=2, label=f'Média: {mean_latency:.1f}ms')
        ax.axhline(y=min_latency, color='#4CAF50', linestyle='--', linewidth=1.5, label=f'Mín: {min_latency:.1f}ms')
        ax.axhline(y=max_latency, color='#F44336', linestyle='--', linewidth=1.5, label=f'Máx: {max_latency:.1f}ms')
        ax.axhline(y=p95_latency, color='#FF9800', linestyle=':', linewidth=2, label=f'p95: {p95_latency:.1f}ms')
        ax.axhline(y=p99_latency, color='#9C27B0', linestyle=':', linewidth=2, label=f'p99: {p99_latency:.1f}ms')

        # Criar textbox com estatísticas de distribuição
        stats_text = f'''Distribuição de Requisições (n={total_reqs}):
━━━━━━━━━━━━━━━━━━━━━━━━━━
Média:   ↑ {above_mean:4d} ({above_mean/total_reqs*100:5.1f}%)  |  ↓ {below_mean:4d} ({below_mean/total_reqs*100:5.1f}%)
p95:     ↑ {above_p95:4d} ({above_p95/total_reqs*100:5.1f}%)  |  ↓ {below_p95:4d} ({below_p95/total_reqs*100:5.1f}%)
p99:     ↑ {above_p99:4d} ({above_p99/total_reqs*100:5.1f}%)  |  ↓ {below_p99:4d} ({below_p99/total_reqs*100:5.1f}%)'''

        # Adicionar textbox no canto superior direito
        ax.text(0.98, 0.97, stats_text,
                transform=ax.transAxes,
                fontsize=9,
                verticalalignment='top',
                horizontalalignment='right',
                bbox=dict(boxstyle='round', facecolor='white', alpha=0.9, edgecolor='#2196F3', linewidth=2),
                family='monospace')

        ax.set_xlabel('Sequência de Requisições')
        ax.set_ylabel('Latência (ms)')
        ax.set_title(f'{service_name.upper()} - Latência ao Longo do Tempo\nMédia: {mean_latency:.1f}ms | Mín: {min_latency:.1f}ms | Máx: {max_latency:.1f}ms | p95: {p95_latency:.1f}ms | p99: {p99_latency:.1f}ms')
        ax.legend(loc='upper left', fontsize=8)
        ax.grid(True, alpha=0.3)

        # Marcar transições de fase
        self._add_phase_transitions(ax, df_sorted)

        plt.tight_layout()
        plt.savefig(self.charts_dir / f'{service_name}_latency_timeline.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print(f"    ✓ {service_name}_latency_timeline.png")

    def _plot_latency_percentiles_consolidated(self, latency_data):
        """Gráfico consolidado de percentis de latência por serviço"""
        fig, ax = plt.subplots(figsize=(12, 8))

        services = []
        p50_values = []
        p95_values = []
        p99_values = []

        for item in latency_data:
            service = item['service']
            data = item['data']

            services.append(service)
            p50_values.append(data.quantile(0.50))
            p95_values.append(data.quantile(0.95))
            p99_values.append(data.quantile(0.99))

        x = np.arange(len(services))
        width = 0.25

        bars1 = ax.bar(x - width, p50_values, width, label='p50 (Mediana)', color='#4CAF50')
        bars2 = ax.bar(x, p95_values, width, label='p95', color='#FF9800')
        bars3 = ax.bar(x + width, p99_values, width, label='p99', color='#F44336')

        # Adicionar valores nas barras
        for bars in [bars1, bars2, bars3]:
            for bar in bars:
                height = bar.get_height()
                ax.text(bar.get_x() + bar.get_width()/2., height,
                       f'{height:.1f}',
                       ha='center', va='bottom', fontsize=9, fontweight='bold')

        ax.set_xlabel('Serviço')
        ax.set_ylabel('Latência (ms)')
        ax.set_title('Percentis de Latência por Serviço\np50 (Mediana) | p95 | p99')
        ax.set_xticks(x)
        ax.set_xticklabels(services, rotation=45, ha='right')
        ax.legend()
        ax.grid(True, alpha=0.3, axis='y')

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'latency_percentiles_consolidated.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print(f"    ✓ latency_percentiles_consolidated.png")

    def _plot_http_size_metrics(self, df, service_name, timestamp_col):
        """Tamanho de Requisição e Resposta"""
        if timestamp_col is None:
            return

        req_size_col = self._find_column(df, ['requestSizeBytes', 'request_size_bytes'])
        resp_size_col = self._find_column(df, ['responseSizeBytes', 'response_size_bytes'])

        if req_size_col is None or resp_size_col is None:
            return

        fig, ax = plt.subplots(figsize=(14, 6))

        # Ordenar por timestamp
        df_sorted = df.sort_values(timestamp_col)

        # Plot request size
        ax.plot(range(len(df_sorted)), df_sorted[req_size_col],
               label='Request (bytes)', color='#2196F3', linewidth=2)

        # Plot response size
        ax.plot(range(len(df_sorted)), df_sorted[resp_size_col],
               label='Response (bytes)', color='#FF9800', linewidth=2)

        ax.set_xlabel('Sequência de Requisições')
        ax.set_ylabel('Bytes')
        ax.set_title(f'{service_name.upper()} - Tamanho de Requisição e Resposta')
        ax.legend(loc='upper left')
        ax.grid(True, alpha=0.3)

        # Marcar transições de fase
        self._add_phase_transitions(ax, df_sorted)

        plt.tight_layout()
        plt.savefig(self.charts_dir / f'{service_name}_size_metrics.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print(f"    ✓ {service_name}_size_metrics.png")

    def _plot_maestro_exception_types(self, df, service_name):
        """Tipos de exceções (específico para Maestro)"""
        if 'exceptionType' not in df.columns:
            return

        fig, ax = plt.subplots(figsize=(10, 8))

        # Contar exceções
        exception_counts = df['exceptionType'].value_counts()

        # Adicionar "Sem Exceção"
        no_exception = df['exceptionType'].isna().sum()
        if no_exception > 0:
            exception_counts['Sem Exceção'] = no_exception

        # Cores
        colors = ['#4CAF50' if label == 'Sem Exceção' else '#F44336'
                 for label in exception_counts.index]

        # Limitar a top 10
        if len(exception_counts) > 10:
            exception_counts = exception_counts.head(10)
            colors = colors[:10]

        ax.pie(exception_counts.values, labels=exception_counts.index, colors=colors,
              autopct='%1.1f%%', startangle=90, textprops={'fontsize': 9})
        ax.set_title(f'{service_name.UPPER()} - Tipos de Exceções', fontsize=14, fontweight='bold')

        plt.tight_layout()
        plt.savefig(self.charts_dir / f'{service_name}_exception_types.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print(f"    ✓ {service_name}_exception_types.png")

    # ============================================================
    # HELPER METHODS
    # ============================================================

    def _find_column(self, df, candidates):
        """Encontra a primeira coluna que existe no DataFrame"""
        for col in candidates:
            if col in df.columns:
                return col
        return None

    def _load_timeline_json(self):
        """Carrega arquivo timeline-execution.json se existir"""
        if not self.timeline_json_path.exists():
            return None

        try:
            with open(self.timeline_json_path, 'r', encoding='utf-8') as f:
                data = json.load(f)
            return data
        except Exception as e:
            print(f"⚠ Erro ao carregar {self.timeline_json_path}: {e}")
            return None

    def _apply_custom_style(self):
        """Aplica tema customizado aos gráficos"""
        style_path = Path(__file__).parent / 'yc_theme.mplstyle'

        if style_path.exists():
            try:
                plt.style.use(str(style_path))
                print(f"✓ Tema customizado aplicado: {style_path.name}")
            except Exception as e:
                print(f"⚠ Erro ao aplicar tema customizado: {e}")
                print("  Usando tema padrão.")
        else:
            # Aplicar configurações básicas inline
            plt.rcParams['figure.dpi'] = DEFAULT_DPI
            plt.rcParams['savefig.dpi'] = DEFAULT_DPI
            plt.rcParams['savefig.bbox'] = 'tight'
            plt.rcParams['savefig.facecolor'] = 'white'
            if CUSTOM_MODULES_AVAILABLE:
                plt.rcParams['axes.prop_cycle'] = plt.cycler(color=COLORBLIND_PALETTE)

    def _generate_index_html(self):
        """Gera arquivo index.html a partir do template"""
        template_path = Path(__file__).parent / 'index_template.html'
        output_path = self.charts_dir / 'index.html'

        if not template_path.exists():
            print(f"⚠ Template não encontrado: {template_path}")
            return

        try:
            # Ler template
            with open(template_path, 'r', encoding='utf-8') as f:
                html_content = f.read()

            # Substituir placeholders
            html_content = html_content.replace('{TIMELINE_ID}', self.timeline_id)
            html_content = html_content.replace('{GENERATED_DATE}',
                datetime.now().strftime('%Y-%m-%d %H:%M:%S'))

            # Salvar arquivo final
            with open(output_path, 'w', encoding='utf-8') as f:
                f.write(html_content)

            print(f"\n📄 index.html gerado: {output_path}")

        except Exception as e:
            print(f"⚠ Erro ao gerar index.html: {e}")

    # ============================================================
    # TIMELINE ANALYSIS CHARTS (JSON-based)
    # ============================================================

    def generate_timeline_charts(self):
        """Gera gráficos baseados em timeline-execution.json"""
        if not self.timeline_data:
            return

        # 1. Executive Summary Dashboard
        self._plot_executive_summary()

        # 2. Phase Request Breakdown
        self._plot_phase_request_breakdown()

        # 3. CQRS Command Distribution
        self._plot_cqrs_command_distribution()

        # 4. Throughput Comparison
        self._plot_throughput_comparison()

        # 5. Phase Execution Timeline (Gantt)
        self._plot_phase_execution_timeline()

        # 6. Load vs Infrastructure Correlation (requer CSVs também)
        if self.cluster_metrics_dir.exists():
            self._plot_load_vs_infrastructure_correlation()

        # 7. Phase Command Latency Correlation
        if self.http_metrics_dir.exists():
            self._plot_phase_command_latency_correlation()

        # 8. Service Latency Breakdown
        if self.http_metrics_dir.exists():
            self._plot_service_latency_breakdown()

    def _plot_executive_summary(self):
        """Dashboard executivo com KPIs principais"""
        fig = plt.figure(figsize=FIGSIZE_PRESETS.get('dashboard', (16, 10)))

        # Grid 2x3 para 6 KPIs
        gs = fig.add_gridspec(2, 3, hspace=0.3, wspace=0.3)

        # Extrair dados
        total_workflows = self.timeline_data.get('totalWorkflows', 0)
        completed_workflows = self.timeline_data.get('completedWorkflows', 0)
        failed_workflows = self.timeline_data.get('failedWorkflows', 0)
        success_rate = self.timeline_data.get('successRate', 0)
        duration_ms = self.timeline_data.get('durationMs', 0)
        total_phases = self.timeline_data.get('totalPhases', 0)

        # Calcular total de requisições
        total_requests = 0
        cqrs_commands = 0
        entity_creates = 0

        for phase in self.timeline_data.get('phases', []):
            for scenario in phase.get('scenarios', []):
                workflow = scenario.get('workflow', {})
                count = scenario.get('count', 0)
                steps = workflow.get('steps', [])

                for step in steps:
                    if step.get('stepType') == 'entity-create':
                        entity_creates += count
                    else:
                        cqrs_commands += count

        total_requests = cqrs_commands + entity_creates

        # Calcular throughput médio (req/min)
        duration_minutes = duration_ms / 60000 if duration_ms > 0 else 1
        avg_throughput = total_requests / duration_minutes if duration_minutes > 0 else 0

        # KPI 1: Total Workflows
        ax1 = fig.add_subplot(gs[0, 0])
        if CUSTOM_MODULES_AVAILABLE:
            create_kpi_card(ax1, completed_workflows, 'Workflows Executados',
                          color=COLORS['success'], format_func=format_number,
                          comparison={'value': f'{total_workflows} planejados', 'trend': 'neutral'})
        else:
            ax1.text(0.5, 0.5, f'{completed_workflows}\nWorkflows', ha='center', va='center', fontsize=20)
            ax1.axis('off')

        # KPI 2: Success Rate
        ax2 = fig.add_subplot(gs[0, 1])
        color_sr = COLORS['success'] if CUSTOM_MODULES_AVAILABLE and success_rate >= 99 else \
                   COLORS.get('warning', '#F18F01') if success_rate >= 95 else \
                   COLORS.get('danger', '#C73E1D')
        if CUSTOM_MODULES_AVAILABLE:
            create_kpi_card(ax2, success_rate, 'Taxa de Sucesso', unit='%',
                          color=color_sr, format_func=lambda x: f'{x:.1f}')
        else:
            ax2.text(0.5, 0.5, f'{success_rate:.1f}%\nSucesso', ha='center', va='center', fontsize=20)
            ax2.axis('off')

        # KPI 3: Duração Total
        ax3 = fig.add_subplot(gs[0, 2])
        if CUSTOM_MODULES_AVAILABLE:
            create_kpi_card(ax3, duration_ms, 'Duração Total',
                          color=COLORS['primary'], format_func=format_duration)
        else:
            duration_str = f'{duration_ms/60000:.1f}min' if duration_ms < 3600000 else f'{duration_ms/3600000:.1f}h'
            ax3.text(0.5, 0.5, f'{duration_str}\nDuração', ha='center', va='center', fontsize=20)
            ax3.axis('off')

        # KPI 4: Total Requisições
        ax4 = fig.add_subplot(gs[1, 0])
        if CUSTOM_MODULES_AVAILABLE:
            create_kpi_card(ax4, total_requests, 'Total de Requisições',
                          color=COLORS['info'], format_func=format_number,
                          comparison={'value': f'{cqrs_commands} CQRS + {entity_creates} Entity', 'trend': 'neutral'})
        else:
            ax4.text(0.5, 0.5, f'{total_requests}\nRequisições', ha='center', va='center', fontsize=20)
            ax4.axis('off')

        # KPI 5: Throughput Médio
        ax5 = fig.add_subplot(gs[1, 1])
        if CUSTOM_MODULES_AVAILABLE:
            create_kpi_card(ax5, avg_throughput, 'Throughput Médio', unit='req/min',
                          color=COLORS['accent'], format_func=lambda x: f'{x:.1f}')
        else:
            ax5.text(0.5, 0.5, f'{avg_throughput:.1f}\nreq/min', ha='center', va='center', fontsize=20)
            ax5.axis('off')

        # KPI 6: Falhas
        ax6 = fig.add_subplot(gs[1, 2])
        color_fail = COLORS.get('danger', '#C73E1D') if failed_workflows > 0 else COLORS.get('success', '#06A77D')
        if CUSTOM_MODULES_AVAILABLE:
            create_kpi_card(ax6, failed_workflows, 'Workflows Falhados',
                          color=color_fail, format_func=format_number)
        else:
            ax6.text(0.5, 0.5, f'{failed_workflows}\nFalhas', ha='center', va='center', fontsize=20)
            ax6.axis('off')

        # Título geral
        fig.suptitle('Executive Summary - Timeline Execution',
                    fontsize=18, fontweight='bold', y=0.98)

        # Salvar
        plt.tight_layout()
        plt.savefig(self.charts_dir / '00_executive_summary.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ 00_executive_summary.png")

    def _plot_phase_request_breakdown(self):
        """Breakdown de requisições por fase (CQRS vs Entity-Create)"""
        fig, ax = plt.subplots(figsize=FIGSIZE_PRESETS.get('wide', (14, 6)))

        phases = self.timeline_data.get('phases', [])
        phase_names = []
        cqrs_counts = []
        entity_counts = []

        for phase in phases:
            phase_name = f"Phase {phase.get('phaseId', '')[:2]}"
            phase_names.append(phase_name)

            cqrs = 0
            entity = 0

            for scenario in phase.get('scenarios', []):
                workflow = scenario.get('workflow', {})
                count = scenario.get('count', 0)
                steps = workflow.get('steps', [])

                for step in steps:
                    if step.get('stepType') == 'entity-create':
                        entity += count
                    else:
                        cqrs += count

            cqrs_counts.append(cqrs)
            entity_counts.append(entity)

        x = np.arange(len(phase_names))
        width = 0.6

        # Barras empilhadas
        color_cqrs = REQUEST_TYPE_COLORS.get('cqrs', '#2E86AB') if CUSTOM_MODULES_AVAILABLE else '#2E86AB'
        color_entity = REQUEST_TYPE_COLORS.get('entity-create', '#06A77D') if CUSTOM_MODULES_AVAILABLE else '#06A77D'

        bars1 = ax.bar(x, cqrs_counts, width, label='Comandos CQRS', color=color_cqrs, **BAR_CONFIG if CUSTOM_MODULES_AVAILABLE else {})
        bars2 = ax.bar(x, entity_counts, width, bottom=cqrs_counts, label='Entity-Create (CRUD)', color=color_entity, **BAR_CONFIG if CUSTOM_MODULES_AVAILABLE else {})

        # Adicionar valores
        for i, (c, e) in enumerate(zip(cqrs_counts, entity_counts)):
            total = c + e
            ax.text(i, total + max(cqrs_counts + entity_counts) * 0.02, str(total),
                   ha='center', va='bottom', fontsize=10, fontweight='bold')

        ax.set_xlabel('Fase', fontsize=12)
        ax.set_ylabel('Número de Requisições', fontsize=12)
        ax.set_title('Breakdown de Requisições por Fase\nCQRS Commands vs Entity-Create (CRUD)', fontsize=14, fontweight='bold')
        ax.set_xticks(x)
        ax.set_xticklabels(phase_names)
        ax.legend(loc='upper left', fontsize=11)

        if CUSTOM_MODULES_AVAILABLE:
            add_grid(ax, axis='y')
            despine(ax)
        else:
            ax.grid(axis='y', alpha=0.3)

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'phase_request_breakdown.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ phase_request_breakdown.png")


    def _plot_cqrs_command_distribution(self):
        """Distribuição de comandos CQRS por tipo"""
        # Contar comandos por tipo
        command_counts = {}

        for phase in self.timeline_data.get('phases', []):
            for scenario in phase.get('scenarios', []):
                workflow = scenario.get('workflow', {})
                count = scenario.get('count', 0)
                steps = workflow.get('steps', [])

                for step in steps:
                    if step.get('stepType') != 'entity-create':
                        cmd_name = step.get('commandName')
                        if cmd_name:
                            command_counts[cmd_name] = command_counts.get(cmd_name, 0) + count

        if not command_counts:
            print("    ⊘ Nenhum comando CQRS encontrado")
            return

        # Ordenar por frequência
        sorted_commands = sorted(command_counts.items(), key=lambda x: x[1], reverse=True)
        commands = [c[0] for c in sorted_commands]
        counts = [c[1] for c in sorted_commands]

        # Cores semânticas
        if CUSTOM_MODULES_AVAILABLE:
            colors = [CQRS_COMMAND_COLORS.get(cmd, COLORS['neutral']) for cmd in commands]
        else:
            colors = plt.cm.tab10(np.linspace(0, 1, len(commands)))

        fig, ax = plt.subplots(figsize=FIGSIZE_PRESETS.get('standard', (10, 6)))

        ax.barh(commands, counts, color=colors, edgecolor='black', linewidth=0.8)

        # Adicionar valores
        for i, (cmd, cnt) in enumerate(zip(commands, counts)):
            ax.text(cnt + max(counts) * 0.01, i, str(cnt),
                   va='center', ha='left', fontsize=10, fontweight='bold')

        ax.set_xlabel('Quantidade', fontsize=12)
        ax.set_title('Distribuição de Comandos CQRS', fontsize=14, fontweight='bold')
        ax.invert_yaxis()

        if CUSTOM_MODULES_AVAILABLE:
            add_grid(ax, axis='x')
            despine(ax)
        else:
            ax.grid(axis='x', alpha=0.3)

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'cqrs_command_distribution.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ cqrs_command_distribution.png")


    def _plot_throughput_comparison(self):
        """Throughput real vs planejado por fase"""
        fig, ax = plt.subplots(figsize=FIGSIZE_PRESETS.get('wide', (14, 6)))

        phases = self.timeline_data.get('phases', [])
        phase_indices = []
        real_throughput = []
        planned_throughput = []

        for i, phase in enumerate(phases):
            phase_indices.append(i + 1)

            # Calcular requisições totais da fase
            total_reqs = 0
            for scenario in phase.get('scenarios', []):
                workflow = scenario.get('workflow', {})
                count = scenario.get('count', 0)
                steps = workflow.get('steps', [])
                total_reqs += count * len(steps)

            # Duração real em minutos
            duration_ms = phase.get('durationMs', 0)
            duration_min = duration_ms / 60000 if duration_ms > 0 else 1

            # Throughput real
            real_tp = total_reqs / duration_min if duration_min > 0 else 0
            real_throughput.append(real_tp)

            # Throughput planejado (baseado em config da fase)
            phase_config = self.timeline_data.get('config', {}).get('phases', [])[i] if i < len(self.timeline_data.get('config', {}).get('phases', [])) else {}
            planned_duration = phase_config.get('durationMinutes', duration_min)
            planned_tp = total_reqs / planned_duration if planned_duration > 0 else real_tp
            planned_throughput.append(planned_tp)

        # Plot linhas
        color_real = COLORS.get('primary', '#2E86AB') if CUSTOM_MODULES_AVAILABLE else '#2E86AB'
        color_planned = COLORS.get('warning', '#F18F01') if CUSTOM_MODULES_AVAILABLE else '#F18F01'

        ax.plot(phase_indices, real_throughput, marker='o', linewidth=2, markersize=8,
               label='Throughput Real', color=color_real)
        ax.plot(phase_indices, planned_throughput, marker='s', linewidth=2, markersize=8,
               linestyle='--', label='Throughput Planejado', color=color_planned, alpha=0.7)

        # Área sombreada mostrando desvio
        ax.fill_between(phase_indices, real_throughput, planned_throughput,
                        alpha=0.2, color=color_real)

        ax.set_xlabel('Fase', fontsize=12)
        ax.set_ylabel('Requisições por Minuto', fontsize=12)
        ax.set_title('Throughput Real vs Planejado por Fase', fontsize=14, fontweight='bold')
        ax.set_xticks(phase_indices)
        ax.legend(loc='best', fontsize=11)

        if CUSTOM_MODULES_AVAILABLE:
            add_grid(ax, axis='y')
            despine(ax)
        else:
            ax.grid(axis='y', alpha=0.3)

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'phase_throughput_comparison.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ phase_throughput_comparison.png")


    def _plot_phase_execution_timeline(self):
        """Gantt chart de execução de fases"""
        fig, ax = plt.subplots(figsize=FIGSIZE_PRESETS.get('wide', (14, 6)))

        phases = self.timeline_data.get('phases', [])
        y_positions = np.arange(len(phases))

        # Função helper para parsing de timestamps com nanossegundos
        def parse_timestamp(ts_str):
            """Parse timestamp removendo nanossegundos se necessário"""
            if not ts_str:
                return datetime.now()
            # Remover 'Z' e adicionar timezone
            ts_str = ts_str.replace('Z', '+00:00')
            # Truncar nanossegundos para microssegundos (6 dígitos após o ponto)
            if '.' in ts_str:
                parts = ts_str.split('.')
                if len(parts) == 2:
                    fractional = parts[1].split('+')[0].split('-')[0]
                    if len(fractional) > 6:
                        # Truncar para 6 dígitos
                        ts_str = ts_str.replace(fractional, fractional[:6])
            return datetime.fromisoformat(ts_str)

        # Converter timestamps
        start_time_global = parse_timestamp(self.timeline_data.get('startTime', ''))

        for i, phase in enumerate(phases):
            phase_name = phase.get('phaseName', f'Phase {i+1}')[:30]
            actual_start = parse_timestamp(phase.get('actualStartTime', ''))
            end_time = parse_timestamp(phase.get('endTime', ''))
            duration_ms = phase.get('durationMs', 0)

            # Status
            status = phase.get('status', 'UNKNOWN')
            if status == 'COMPLETED':
                color = COLORS.get('success', '#06A77D') if CUSTOM_MODULES_AVAILABLE else '#06A77D'
            elif status == 'FAILED':
                color = COLORS.get('danger', '#C73E1D') if CUSTOM_MODULES_AVAILABLE else '#C73E1D'
            else:
                color = COLORS.get('warning', '#F18F01') if CUSTOM_MODULES_AVAILABLE else '#F18F01'

            # Desenhar barra
            duration_delta = timedelta(milliseconds=duration_ms)
            ax.barh(i, duration_delta, left=actual_start, height=0.6,
                   color=color, edgecolor='black', linewidth=0.8, alpha=0.8)

            # Label
            duration_str = format_duration(duration_ms) if CUSTOM_MODULES_AVAILABLE else f'{duration_ms/1000:.0f}s'
            ax.text(actual_start, i, f' {phase_name} ({duration_str})',
                   va='center', ha='left', fontsize=9, fontweight='bold')

        ax.set_yticks(y_positions)
        ax.set_yticklabels([f'Fase {i+1}' for i in range(len(phases))])
        ax.set_xlabel('Tempo', fontsize=12)
        ax.set_title('Timeline de Execução de Fases (Gantt Chart)', fontsize=14, fontweight='bold')

        # Formatação de eixo X
        ax.xaxis.set_major_formatter(mdates.DateFormatter('%H:%M'))
        plt.xticks(rotation=45, ha='right')

        if CUSTOM_MODULES_AVAILABLE:
            add_grid(ax, axis='x')
            despine(ax)
        else:
            ax.grid(axis='x', alpha=0.3)

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'phase_execution_timeline.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ phase_execution_timeline.png")


    def _calculate_request_rate_from_timeline(self):
        """Calcula taxa de requisições (req/min) a partir do timeline JSON"""
        if not self.timeline_data:
            return None

        # Função helper para parsing de timestamps com nanossegundos
        def parse_timestamp(ts_str):
            if not ts_str:
                return datetime.now()
            ts_str = ts_str.replace('Z', '+00:00')
            if '.' in ts_str:
                parts = ts_str.split('.')
                if len(parts) == 2:
                    fractional = parts[1].split('+')[0].split('-')[0]
                    if len(fractional) > 6:
                        ts_str = ts_str.replace(fractional, fractional[:6])
            return datetime.fromisoformat(ts_str)

        data_points = []

        for phase in self.timeline_data.get('phases', []):
            # Calcular total de requisições da fase
            total_reqs = 0
            for scenario in phase.get('scenarios', []):
                workflow = scenario.get('workflow', {})
                count = scenario.get('count', 0)
                steps = workflow.get('steps', [])
                total_reqs += count * len(steps)

            # Parse timestamps
            start_time = parse_timestamp(phase.get('actualStartTime', ''))
            end_time = parse_timestamp(phase.get('endTime', ''))
            duration_ms = phase.get('durationMs', 0)
            duration_min = duration_ms / 60000 if duration_ms > 0 else 1

            # Calcular req/min planejado (distribuição uniforme)
            req_per_min = total_reqs / duration_min if duration_min > 0 else 0

            # Criar pontos ao longo da fase (amostragem a cada 10 segundos)
            num_samples = max(int(duration_min * 6), 2)  # 6 amostras por minuto
            time_delta = (end_time - start_time) / num_samples

            for i in range(num_samples):
                timestamp = start_time + (time_delta * i)
                data_points.append({
                    'timestamp': timestamp,
                    'calculated_req_per_min': req_per_min,
                    'phase_index': phase.get('phaseIndex', 0)
                })

        if not data_points:
            return None

        df = pd.DataFrame(data_points)
        # Converter de UTC para horário local (UTC-3 Brasil)
        df['timestamp'] = df['timestamp'] - pd.Timedelta(hours=3)
        return df

    def _get_actual_request_rate_from_http(self):
        """Calcula taxa de requisições real a partir dos HTTP CSVs (janelas de 1 minuto)"""
        http_csv_files = list(self.http_metrics_dir.glob("*-http-requests.csv"))

        if not http_csv_files:
            return None

        # Combinar todos os CSVs de HTTP requests
        all_requests = []
        for csv_file in http_csv_files:
            try:
                df = pd.read_csv(csv_file)
                if 'request_time' in df.columns:
                    all_requests.append(df[['request_time', 'phase_index']])
                elif 'requestTime' in df.columns:
                    df_renamed = df.rename(columns={'requestTime': 'request_time'})
                    all_requests.append(df_renamed[['request_time', 'phase_index']])
            except Exception as e:
                print(f"    ⚠ Erro ao ler {csv_file.name}: {e}")
                continue

        if not all_requests:
            return None

        # Concatenar todos os dataframes
        df_combined = pd.concat(all_requests, ignore_index=True)
        df_combined['request_time'] = pd.to_datetime(df_combined['request_time'])
        # Converter de UTC para horário local (UTC-3 Brasil)
        df_combined['request_time'] = df_combined['request_time'] - pd.Timedelta(hours=3)

        # Agrupar por janelas de 1 minuto
        df_combined = df_combined.set_index('request_time')
        df_resampled = df_combined.resample('1min').agg({
            'phase_index': 'first'  # Pegar o phase_index do primeiro request da janela
        })
        df_resampled['actual_req_per_min'] = df_combined.resample('1min').size()

        # Reset index para ter timestamp como coluna
        df_resampled = df_resampled.reset_index()
        df_resampled.rename(columns={'request_time': 'timestamp'}, inplace=True)

        return df_resampled

    def _plot_load_vs_infrastructure_correlation(self):
        """Correlação entre carga de requisições e infraestrutura"""
        # Carregar deployment metrics
        deployment_csv = list(self.cluster_metrics_dir.glob("*deployment-metrics.csv"))
        if not deployment_csv:
            print("    ⊘ deployment-metrics.csv não encontrado")
            return

        df_deploy = pd.read_csv(deployment_csv[0])
        df_deploy['timestamp'] = pd.to_datetime(df_deploy['timestamp'])
        # Deployment CSV já está em horário local (UTC-3) - não converter

        # Calcular request rates (já convertidos para UTC-3 nos métodos auxiliares)
        df_calculated_rate = self._calculate_request_rate_from_timeline()
        df_actual_rate = self._get_actual_request_rate_from_http()

        # Agregar dados de infraestrutura
        df_agg = df_deploy.groupby('timestamp').agg({
            'avgCpuUsage': lambda x: x.str.replace('m', '').astype(float).sum(),
            'currentReplicas': 'sum'
        }).reset_index()

        # Criar figura com 3 subplots
        fig, (ax1, ax2, ax3) = plt.subplots(3, 1, figsize=FIGSIZE_PRESETS.get('tall', (14, 12)), sharex=True)

        color_req_calc = COLORS.get('warning', '#F18F01') if CUSTOM_MODULES_AVAILABLE else '#F18F01'
        color_req_real = COLORS.get('primary', '#2E86AB') if CUSTOM_MODULES_AVAILABLE else '#2E86AB'
        color_cpu = COLORS.get('danger', '#C73E1D') if CUSTOM_MODULES_AVAILABLE else '#C73E1D'
        color_pods = COLORS.get('success', '#06A77D') if CUSTOM_MODULES_AVAILABLE else '#06A77D'

        # Subplot 1: Requisições/min (calculada do JSON + real do CSV)
        has_data = False

        if df_calculated_rate is not None:
            ax1.plot(df_calculated_rate['timestamp'], df_calculated_rate['calculated_req_per_min'],
                    label='Req/min Calculada (Timeline JSON)', color=color_req_calc,
                    linestyle='--', linewidth=2, alpha=0.7)
            ax1.fill_between(df_calculated_rate['timestamp'], df_calculated_rate['calculated_req_per_min'],
                            alpha=0.2, color=color_req_calc)
            has_data = True

        if df_actual_rate is not None:
            ax1.plot(df_actual_rate['timestamp'], df_actual_rate['actual_req_per_min'],
                    label='Req/min Real (HTTP Requests)', color=color_req_real,
                    linewidth=2.5, marker='o', markersize=4)
            ax1.fill_between(df_actual_rate['timestamp'], df_actual_rate['actual_req_per_min'],
                            alpha=0.15, color=color_req_real)
            has_data = True

        if not has_data:
            ax1.text(0.5, 0.5, 'Dados de request-rate não disponíveis',
                    ha='center', va='center', transform=ax1.transAxes, fontsize=12, style='italic')

        ax1.set_ylabel('Requisições/min', fontsize=11)
        ax1.set_title('Correlação: Carga vs Infraestrutura\n(Horário Local UTC-3)', fontsize=14, fontweight='bold')
        if has_data:
            ax1.legend(loc='upper left', fontsize=9)

        # Subplot 2: CPU total
        ax2.plot(df_agg['timestamp'], df_agg['avgCpuUsage'], color=color_cpu, linewidth=2)
        ax2.fill_between(df_agg['timestamp'], df_agg['avgCpuUsage'], alpha=0.2, color=color_cpu)
        ax2.set_ylabel('CPU Total (millicores)', fontsize=11)

        # Subplot 3: Total de pods
        ax3.plot(df_agg['timestamp'], df_agg['currentReplicas'], color=color_pods, linewidth=2, marker='o', markersize=4)
        ax3.fill_between(df_agg['timestamp'], df_agg['currentReplicas'], alpha=0.2, color=color_pods)
        ax3.set_ylabel('Total de Pods', fontsize=11)
        ax3.set_xlabel('Tempo', fontsize=12)

        # Marcar transições de fase em todos os subplots
        if 'phaseIndex' in df_deploy.columns:
            phase_changes = df_deploy[df_deploy['phaseIndex'].diff() != 0]
            for idx, row in phase_changes.iterrows():
                if pd.notna(row['phaseIndex']):
                    for ax in [ax1, ax2, ax3]:
                        ax.axvline(x=row['timestamp'], color='#E91E63', linestyle='--', alpha=0.7, linewidth=1.5)

        # Formatação
        for ax in [ax1, ax2, ax3]:
            if CUSTOM_MODULES_AVAILABLE:
                add_grid(ax, axis='y')
                despine(ax)
            else:
                ax.grid(axis='y', alpha=0.3)

        ax3.xaxis.set_major_formatter(mdates.DateFormatter('%H:%M:%S'))
        plt.xticks(rotation=45, ha='right')

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'load_vs_infrastructure_correlation.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ load_vs_infrastructure_correlation.png")

    def _plot_phase_command_latency_correlation(self):
        """Correlação entre fases, comandos e latência (4 painéis)"""
        # Carregar dados de HTTP requests
        http_csv_files = list(self.http_metrics_dir.glob("*-http-requests.csv"))

        if not http_csv_files:
            print("    ⊘ Nenhum arquivo HTTP requests encontrado")
            return

        # Combinar todos os CSVs
        all_data = []
        for csv_file in http_csv_files:
            try:
                df = pd.read_csv(csv_file)
                if 'command_name' in df.columns and 'duration_ms' in df.columns:
                    all_data.append(df)
            except Exception as e:
                print(f"    ⚠ Erro ao ler {csv_file.name}: {e}")
                continue

        if not all_data:
            print("    ⊘ Nenhum dado de comando/latência encontrado")
            return

        df_combined = pd.concat(all_data, ignore_index=True)

        # Filtrar apenas comandos CQRS (não-None e não-NaN)
        df_cqrs = df_combined[df_combined['command_name'].notna()].copy()

        if len(df_cqrs) == 0:
            print("    ⊘ Nenhum comando CQRS encontrado")
            return

        # Parse timestamp
        if 'request_time' in df_cqrs.columns:
            df_cqrs['request_time'] = pd.to_datetime(df_cqrs['request_time'])
            # Converter de UTC para horário local (UTC-3 Brasil)
            df_cqrs['request_time'] = df_cqrs['request_time'] - pd.Timedelta(hours=3)

        # Criar figura com 4 subplots (2x2)
        fig = plt.figure(figsize=FIGSIZE_PRESETS.get('dashboard', (16, 10)))
        gs = fig.add_gridspec(2, 2, hspace=0.3, wspace=0.3)

        ax1 = fig.add_subplot(gs[0, 0])  # Box plots por comando
        ax2 = fig.add_subplot(gs[0, 1])  # Scatter latência × tempo
        ax3 = fig.add_subplot(gs[1, 0])  # Heatmap frequência comando×fase
        ax4 = fig.add_subplot(gs[1, 1])  # Latência média por fase

        # ===== Painel 1: Box plots de latência por comando CQRS =====
        commands = df_cqrs['command_name'].unique()
        latency_by_command = [df_cqrs[df_cqrs['command_name'] == cmd]['duration_ms'].dropna() for cmd in commands]

        # Cores semânticas
        if CUSTOM_MODULES_AVAILABLE:
            colors_cmd = [CQRS_COMMAND_COLORS.get(cmd, COLORS['neutral']) for cmd in commands]
        else:
            colors_cmd = plt.cm.tab10(np.linspace(0, 1, len(commands)))

        bp = ax1.boxplot(latency_by_command, labels=commands, patch_artist=True,
                        showmeans=True, meanline=True)

        for patch, color in zip(bp['boxes'], colors_cmd):
            patch.set_facecolor(color)
            patch.set_alpha(0.7)

        ax1.set_ylabel('Latência (ms)', fontsize=11)
        ax1.set_title('Latência por Comando CQRS\n(box plot com média)', fontsize=12, fontweight='bold')
        ax1.tick_params(axis='x', rotation=45)
        ax1.grid(axis='y', alpha=0.3)

        # ===== Painel 2: Scatter latência × tempo, colorido por comando =====
        if 'request_time' in df_cqrs.columns:
            df_cqrs_sorted = df_cqrs.sort_values('request_time')

            for cmd in commands:
                df_cmd = df_cqrs_sorted[df_cqrs_sorted['command_name'] == cmd]
                if len(df_cmd) > 0:
                    color = CQRS_COMMAND_COLORS.get(cmd, COLORS.get('neutral', '#6C757D')) if CUSTOM_MODULES_AVAILABLE else plt.cm.tab10(list(commands).index(cmd) / len(commands))
                    ax2.scatter(df_cmd['request_time'], df_cmd['duration_ms'],
                              label=cmd, alpha=0.6, s=30, color=color)

            # Marcar transições de fase
            if 'phase_index' in df_cqrs_sorted.columns:
                phase_changes = df_cqrs_sorted[df_cqrs_sorted['phase_index'].diff() != 0]
                for idx, row in phase_changes.iterrows():
                    if pd.notna(row['phase_index']):
                        ax2.axvline(x=row['request_time'], color='#E91E63', linestyle='--',
                                  alpha=0.5, linewidth=1.5)

            ax2.set_xlabel('Tempo (Horário Local UTC-3)', fontsize=11)
            ax2.set_ylabel('Latência (ms)', fontsize=11)
            ax2.set_title('Latência × Tempo (por comando)\ncom marcadores de fase', fontsize=12, fontweight='bold')
            ax2.legend(loc='upper left', fontsize=8, ncol=2)
            ax2.grid(alpha=0.3)
            ax2.xaxis.set_major_formatter(mdates.DateFormatter('%H:%M'))
            plt.setp(ax2.xaxis.get_majorticklabels(), rotation=45, ha='right')

        # ===== Painel 3: Heatmap de frequência comando×fase =====
        if 'phase_index' in df_cqrs.columns:
            # Criar matriz de contagem
            pivot_table = df_cqrs.groupby(['phase_index', 'command_name']).size().unstack(fill_value=0)

            # Plot heatmap
            im = ax3.imshow(pivot_table.T, cmap='YlOrRd', aspect='auto', interpolation='nearest')

            # Configurar eixos
            ax3.set_xticks(range(len(pivot_table.index)))
            ax3.set_xticklabels([f'Fase {int(i)}' for i in pivot_table.index], fontsize=10)
            ax3.set_yticks(range(len(pivot_table.columns)))
            ax3.set_yticklabels(pivot_table.columns, fontsize=10)

            # Adicionar valores nas células
            for i in range(len(pivot_table.columns)):
                for j in range(len(pivot_table.index)):
                    value = pivot_table.iloc[j, i]
                    if value > 0:
                        ax3.text(j, i, str(value), ha='center', va='center',
                               fontsize=9, fontweight='bold', color='white' if value > pivot_table.max().max()/2 else 'black')

            ax3.set_title('Frequência de Comandos por Fase\n(heatmap)', fontsize=12, fontweight='bold')

            # Colorbar
            cbar = plt.colorbar(im, ax=ax3, fraction=0.046, pad=0.04)
            cbar.set_label('Quantidade', rotation=270, labelpad=15, fontsize=10)

        # ===== Painel 4: Latência média por fase (com barras de erro) =====
        if 'phase_index' in df_cqrs.columns:
            phase_stats = df_cqrs.groupby('phase_index')['duration_ms'].agg(['mean', 'std', 'count']).reset_index()
            phase_stats = phase_stats.sort_values('phase_index')

            phases = [f'Fase {int(p)}' for p in phase_stats['phase_index']]
            means = phase_stats['mean']
            stds = phase_stats['std']

            color_phase = COLORS.get('primary', '#2E86AB') if CUSTOM_MODULES_AVAILABLE else '#2E86AB'

            ax4.bar(phases, means, yerr=stds, capsize=5, color=color_phase, alpha=0.7,
                   edgecolor='black', linewidth=0.8)

            # Adicionar valores
            for i, (phase, mean_val) in enumerate(zip(phases, means)):
                ax4.text(i, mean_val + (stds.iloc[i] if pd.notna(stds.iloc[i]) else 0),
                        f'{mean_val:.1f}ms', ha='center', va='bottom', fontsize=9, fontweight='bold')

            ax4.set_ylabel('Latência Média (ms)', fontsize=11)
            ax4.set_title('Latência Média por Fase\n(com desvio padrão)', fontsize=12, fontweight='bold')
            ax4.grid(axis='y', alpha=0.3)
            ax4.tick_params(axis='x', rotation=45)

        # Título geral
        fig.suptitle('Correlação: Fases × Comandos × Latência', fontsize=16, fontweight='bold', y=0.98)

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'phase_command_latency_correlation.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ phase_command_latency_correlation.png")

    def _plot_service_latency_breakdown(self):
        """Latência por service_type (MAESTRO, PERSISTENCE_CRS, PERSISTENCE_Q)"""
        # Carregar dados de HTTP requests
        http_csv_files = list(self.http_metrics_dir.glob("*-http-requests.csv"))

        if not http_csv_files:
            print("    ⊘ Nenhum arquivo HTTP requests encontrado")
            return

        # Combinar todos os CSVs
        all_data = []
        for csv_file in http_csv_files:
            try:
                df = pd.read_csv(csv_file)
                if 'service_type' in df.columns and 'duration_ms' in df.columns:
                    all_data.append(df)
            except Exception as e:
                print(f"    ⚠ Erro ao ler {csv_file.name}: {e}")
                continue

        if not all_data:
            print("    ⊘ Nenhum dado de service_type/latência encontrado")
            return

        df_combined = pd.concat(all_data, ignore_index=True)

        # Filtrar apenas serviços válidos
        df_services = df_combined[df_combined['service_type'].notna()].copy()

        if len(df_services) == 0:
            print("    ⊘ Nenhum service_type encontrado")
            return

        # Parse timestamp
        if 'request_time' in df_services.columns:
            df_services['request_time'] = pd.to_datetime(df_services['request_time'])
            # Converter de UTC para horário local (UTC-3 Brasil)
            df_services['request_time'] = df_services['request_time'] - pd.Timedelta(hours=3)
            df_services = df_services.sort_values('request_time')

        # Criar figura
        fig, ax = plt.subplots(figsize=FIGSIZE_PRESETS.get('wide', (14, 6)))

        services = df_services['service_type'].unique()
        colors_service = plt.cm.Set2(np.linspace(0, 1, len(services)))

        # Plot latência para cada serviço
        for i, service in enumerate(services):
            df_svc = df_services[df_services['service_type'] == service].sort_values('request_time')

            if len(df_svc) > 1:
                # Valores de latência
                ax.plot(df_svc['request_time'], df_svc['duration_ms'],
                       label=f'{service}', linewidth=2.5, color=colors_service[i], marker='o', markersize=3)

        # Marcar transições de fase
        if 'phase_index' in df_services.columns:
            phase_changes = df_services[df_services['phase_index'].diff() != 0]
            for idx, row in phase_changes.iterrows():
                if pd.notna(row['phase_index']):
                    ax.axvline(x=row['request_time'], color='#E91E63', linestyle='--',
                              alpha=0.7, linewidth=1.5)

        ax.set_xlabel('Tempo (Horário Local UTC-3)', fontsize=12)
        ax.set_ylabel('Latência (ms)', fontsize=12)
        ax.set_title('Latência por Serviço\nMAESTRO, PERSISTENCE_CRS, PERSISTENCE_Q, EXP_ROBOT',
                    fontsize=14, fontweight='bold')
        ax.legend(loc='upper left', fontsize=9, ncol=2)
        ax.grid(alpha=0.3)
        ax.xaxis.set_major_formatter(mdates.DateFormatter('%H:%M:%S'))
        plt.xticks(rotation=45, ha='right')

        # Box plot de estatísticas (subpainel inserido)
        ax_inset = ax.inset_axes([0.65, 0.55, 0.32, 0.38])

        latency_by_service = [df_services[df_services['service_type'] == svc]['duration_ms'].dropna() for svc in services]
        bp = ax_inset.boxplot(latency_by_service, labels=services, patch_artist=True, showmeans=True)

        for patch, color in zip(bp['boxes'], colors_service):
            patch.set_facecolor(color)
            patch.set_alpha(0.6)

        ax_inset.set_ylabel('Latência (ms)', fontsize=9)
        ax_inset.set_title('Estatísticas p50/p95/p99', fontsize=9, fontweight='bold')
        ax_inset.tick_params(axis='x', labelsize=8, rotation=45)
        ax_inset.tick_params(axis='y', labelsize=8)
        ax_inset.grid(axis='y', alpha=0.3)

        plt.tight_layout()
        plt.savefig(self.charts_dir / 'service_latency_breakdown.png', dpi=DEFAULT_DPI, bbox_inches='tight')
        plt.close()
        print("    ✓ service_latency_breakdown.png")


def main():
    if len(sys.argv) < 2:
        print("Usage: python3 scripts/generate-charts.py <timelineId>")
        print("Exemplo: python3 scripts/generate-charts.py b3cc86d7-405b-4147-8e1d-21b419da37ae")
        sys.exit(1)

    timeline_id = sys.argv[1]

    # Verificar se diretório existe
    base_dir = Path(f"results/{timeline_id}")
    if not base_dir.exists():
        print(f"❌ ERRO: Diretório não encontrado: {base_dir}")
        print(f"\nTimelines disponíveis:")
        for d in Path("results").glob("*"):
            if d.is_dir():
                print(f"  - {d.name}")
        sys.exit(1)

    # Gerar gráficos
    generator = TimelineChartGenerator(timeline_id)
    generator.generate_all()


if __name__ == "__main__":
    main()
