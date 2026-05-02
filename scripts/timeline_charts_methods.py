# Métodos para gráficos de timeline (a serem inseridos em generate-charts.py)
# Este arquivo contém os métodos _plot_phase_request_breakdown(), _plot_cqrs_command_distribution(),
# _plot_throughput_comparison(), _plot_phase_execution_timeline(), _plot_load_vs_infrastructure_correlation()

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

    # Converter timestamps
    start_time_global = datetime.fromisoformat(self.timeline_data.get('startTime', '').replace('Z', '+00:00'))

    for i, phase in enumerate(phases):
        phase_name = phase.get('phaseName', f'Phase {i+1}')[:30]
        actual_start = datetime.fromisoformat(phase.get('actualStartTime', '').replace('Z', '+00:00'))
        end_time = datetime.fromisoformat(phase.get('endTime', '').replace('Z', '+00:00'))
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


def _plot_load_vs_infrastructure_correlation(self):
    """Correlação entre carga de requisições e infraestrutura"""
    # Carregar deployment metrics
    deployment_csv = list(self.cluster_metrics_dir.glob("*deployment-metrics.csv"))
    if not deployment_csv:
        print("    ⊘ deployment-metrics.csv não encontrado")
        return

    df_deploy = pd.read_csv(deployment_csv[0])
    df_deploy['timestamp'] = pd.to_datetime(df_deploy['timestamp'])

    # Agregar dados
    df_agg = df_deploy.groupby('timestamp').agg({
        'avgCpuUsage': lambda x: x.str.replace('m', '').astype(float).sum(),
        'currentReplicas': 'sum'
    }).reset_index()

    # Criar figura com 3 subplots
    fig, (ax1, ax2, ax3) = plt.subplots(3, 1, figsize=FIGSIZE_PRESETS.get('tall', (14, 12)), sharex=True)

    color_req = COLORS.get('primary', '#2E86AB') if CUSTOM_MODULES_AVAILABLE else '#2E86AB'
    color_cpu = COLORS.get('warning', '#F18F01') if CUSTOM_MODULES_AVAILABLE else '#F18F01'
    color_pods = COLORS.get('success', '#06A77D') if CUSTOM_MODULES_AVAILABLE else '#06A77D'

    # Subplot 1: Requisições/min (placeholder - dados não disponíveis nos CSVs atuais)
    ax1.plot([], [], color=color_req)  # Vazio por enquanto
    ax1.set_ylabel('Requisições/min', fontsize=11)
    ax1.set_title('Correlação: Carga vs Infraestrutura', fontsize=14, fontweight='bold')
    ax1.text(0.5, 0.5, 'Dados de request-rate não disponíveis',
            ha='center', va='center', transform=ax1.transAxes, fontsize=12, style='italic')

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
