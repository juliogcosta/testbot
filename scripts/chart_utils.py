"""
Funções utilitárias para geração de gráficos.

Módulo contendo funções auxiliares reutilizáveis para formatação,
anotações, e aplicação de estilos em visualizações.
"""

import matplotlib.pyplot as plt
import matplotlib.patches as mpatches
from matplotlib.patches import Rectangle
import numpy as np
from datetime import datetime, timedelta
from chart_config import (
    SPINE_CONFIG, GRID_CONFIG, BAR_CONFIG,
    FILL_CONFIG, SAVEFIG_CONFIG, EXPORT_FORMATS
)


def format_number(n):
    """
    Formata grandes números de forma legível.

    Args:
        n: Número a ser formatado

    Returns:
        String formatada (ex: 1000 → 1K, 1500000 → 1.5M)
    """
    if n < 1000:
        return str(int(n))
    elif n < 1000000:
        return f'{n/1000:.1f}K'
    elif n < 1000000000:
        return f'{n/1000000:.1f}M'
    else:
        return f'{n/1000000000:.1f}B'


def format_duration(milliseconds):
    """
    Formata duração em milissegundos para formato legível.

    Args:
        milliseconds: Duração em milissegundos

    Returns:
        String formatada (ex: 125000 → 2m 5s)
    """
    if milliseconds < 1000:
        return f'{int(milliseconds)}ms'
    elif milliseconds < 60000:
        return f'{milliseconds/1000:.1f}s'
    elif milliseconds < 3600000:
        minutes = int(milliseconds / 60000)
        seconds = int((milliseconds % 60000) / 1000)
        return f'{minutes}m {seconds}s' if seconds > 0 else f'{minutes}m'
    else:
        hours = int(milliseconds / 3600000)
        minutes = int((milliseconds % 3600000) / 60000)
        return f'{hours}h {minutes}m' if minutes > 0 else f'{hours}h'


def format_percentage(value, decimals=1):
    """
    Formata valor como percentual.

    Args:
        value: Valor numérico (0-100)
        decimals: Número de casas decimais

    Returns:
        String formatada (ex: 95.5 → 95.5%)
    """
    return f'{value:.{decimals}f}%'


def add_value_labels(ax, orientation='vertical', format_func=None, fontsize=9, offset=0.02):
    """
    Adiciona labels com valores no topo/fim de barras.

    Args:
        ax: Matplotlib axes object
        orientation: 'vertical' ou 'horizontal'
        format_func: Função de formatação customizada
        fontsize: Tamanho da fonte
        offset: Offset proporcional para posicionamento
    """
    if format_func is None:
        format_func = lambda x: f'{x:.0f}'

    if orientation == 'vertical':
        for patch in ax.patches:
            height = patch.get_height()
            if height > 0:
                ax.text(
                    patch.get_x() + patch.get_width() / 2.,
                    height + (ax.get_ylim()[1] * offset),
                    format_func(height),
                    ha='center',
                    va='bottom',
                    fontsize=fontsize,
                    fontweight='bold'
                )
    else:  # horizontal
        for patch in ax.patches:
            width = patch.get_width()
            if width > 0:
                ax.text(
                    width + (ax.get_xlim()[1] * offset),
                    patch.get_y() + patch.get_height() / 2.,
                    format_func(width),
                    ha='left',
                    va='center',
                    fontsize=fontsize,
                    fontweight='bold'
                )


def apply_gradient_fill(ax, x, y, color, alpha=0.2):
    """
    Aplica preenchimento com gradiente sob curva.

    Args:
        ax: Matplotlib axes object
        x: Array de valores X
        y: Array de valores Y
        color: Cor do gradiente
        alpha: Transparência
    """
    ax.fill_between(x, y, alpha=alpha, color=color)


def despine(ax, top=True, right=True, left=False, bottom=False):
    """
    Remove spines (bordas) do gráfico de forma consistente.

    Args:
        ax: Matplotlib axes object
        top, right, left, bottom: Quais spines remover
    """
    if top:
        ax.spines['top'].set_visible(False)
    if right:
        ax.spines['right'].set_visible(False)
    if left:
        ax.spines['left'].set_visible(False)
    if bottom:
        ax.spines['bottom'].set_visible(False)

    # Aplicar cor e espessura aos spines visíveis
    for spine in ax.spines.values():
        if spine.get_visible():
            spine.set_color(SPINE_CONFIG['color'])
            spine.set_linewidth(SPINE_CONFIG['linewidth'])


def create_gantt_bar(ax, y_pos, start_time, end_time, duration_minutes,
                     color, label, height=0.8):
    """
    Cria barra tipo Gantt para timeline.

    Args:
        ax: Matplotlib axes object
        y_pos: Posição Y da barra
        start_time: Tempo de início (datetime)
        end_time: Tempo de fim (datetime)
        duration_minutes: Duração planejada em minutos
        color: Cor da barra
        label: Label da barra
        height: Altura da barra (0-1)

    Returns:
        Rectangle patch
    """
    # Calcular largura em minutos
    actual_duration = (end_time - start_time).total_seconds() / 60

    # Criar barra
    rect = Rectangle(
        (start_time, y_pos - height/2),
        timedelta(minutes=actual_duration),
        height,
        facecolor=color,
        edgecolor='black',
        linewidth=BAR_CONFIG['linewidth'],
        alpha=BAR_CONFIG['alpha']
    )
    ax.add_patch(rect)

    # Adicionar label
    ax.text(
        start_time,
        y_pos,
        f' {label}',
        va='center',
        ha='left',
        fontsize=9,
        fontweight='bold'
    )

    return rect


def add_phase_marker(ax, x_position, label, color='#E91E63', alpha=0.7):
    """
    Adiciona marcador vertical de transição de fase.

    Args:
        ax: Matplotlib axes object
        x_position: Posição X do marcador (timestamp ou índice)
        label: Label do marcador
        color: Cor da linha
        alpha: Transparência
    """
    ax.axvline(
        x=x_position,
        color=color,
        linestyle='--',
        alpha=alpha,
        linewidth=2
    )

    # Adicionar label rotacionado
    ylim = ax.get_ylim()
    ax.text(
        x_position,
        ylim[1] * 0.95,
        label,
        rotation=90,
        verticalalignment='top',
        fontsize=8,
        color=color,
        fontweight='bold'
    )


def create_kpi_card(ax, value, label, unit='', color='#2E86AB',
                    format_func=None, comparison=None):
    """
    Cria card visual tipo KPI para dashboard executivo.

    Args:
        ax: Matplotlib axes object
        value: Valor do KPI
        label: Label do KPI
        unit: Unidade (opcional)
        color: Cor do destaque
        format_func: Função customizada de formatação
        comparison: Dict com 'value' e 'trend' ('up', 'down', 'neutral')
    """
    # Remover todos os spines e ticks
    ax.set_xlim(0, 1)
    ax.set_ylim(0, 1)
    ax.axis('off')

    # Formatar valor
    if format_func:
        value_str = format_func(value)
    else:
        value_str = format_number(value) if isinstance(value, (int, float)) else str(value)

    if unit:
        value_str = f'{value_str} {unit}'

    # Adicionar retângulo de fundo
    rect = Rectangle(
        (0.05, 0.1),
        0.9,
        0.8,
        facecolor='white',
        edgecolor=color,
        linewidth=3,
        alpha=0.1
    )
    ax.add_patch(rect)

    # Adicionar valor principal (grande)
    ax.text(
        0.5,
        0.6,
        value_str,
        ha='center',
        va='center',
        fontsize=28,
        fontweight='bold',
        color=color
    )

    # Adicionar label (pequeno, embaixo)
    ax.text(
        0.5,
        0.3,
        label,
        ha='center',
        va='center',
        fontsize=12,
        color='#34495E'
    )

    # Adicionar comparação/trend (se fornecido)
    if comparison:
        trend_symbol = '▲' if comparison['trend'] == 'up' else '▼' if comparison['trend'] == 'down' else '='
        trend_color = '#06A77D' if comparison['trend'] == 'up' else '#C73E1D' if comparison['trend'] == 'down' else '#6C757D'

        ax.text(
            0.5,
            0.15,
            f'{trend_symbol} {comparison["value"]}',
            ha='center',
            va='center',
            fontsize=10,
            color=trend_color,
            fontweight='bold'
        )


def save_figure(fig, filepath, formats=None, dpi=None):
    """
    Salva figura em múltiplos formatos com configurações consistentes.

    Args:
        fig: Matplotlib figure object
        filepath: Caminho base do arquivo (sem extensão)
        formats: Lista de formatos ['png', 'pdf', 'svg']
        dpi: DPI customizado (usa padrão se None)
    """
    if formats is None:
        formats = EXPORT_FORMATS

    if dpi is None:
        dpi = SAVEFIG_CONFIG['dpi']

    for fmt in formats:
        output_path = f'{filepath}.{fmt}'
        fig.savefig(
            output_path,
            format=fmt,
            dpi=dpi,
            bbox_inches=SAVEFIG_CONFIG['bbox_inches'],
            facecolor=SAVEFIG_CONFIG['facecolor'],
            edgecolor=SAVEFIG_CONFIG['edgecolor']
        )


def calculate_statistics(data):
    """
    Calcula estatísticas descritivas de um array.

    Args:
        data: Array numpy ou list com valores numéricos

    Returns:
        Dict com mean, min, max, std, p50, p95, p99
    """
    data_array = np.array(data)

    return {
        'mean': np.mean(data_array),
        'min': np.min(data_array),
        'max': np.max(data_array),
        'std': np.std(data_array),
        'p50': np.percentile(data_array, 50),
        'p95': np.percentile(data_array, 95),
        'p99': np.percentile(data_array, 99),
        'count': len(data_array),
    }


def add_grid(ax, axis='y', **kwargs):
    """
    Adiciona grid com configurações padrão.

    Args:
        ax: Matplotlib axes object
        axis: 'x', 'y', ou 'both'
        **kwargs: Overrides para GRID_CONFIG
    """
    grid_params = GRID_CONFIG.copy()
    grid_params.update(kwargs)

    ax.grid(axis=axis, **grid_params)


def truncate_label(label, max_length=25):
    """
    Trunca labels longos adicionando elipses.

    Args:
        label: String original
        max_length: Comprimento máximo

    Returns:
        String truncada
    """
    if len(label) <= max_length:
        return label
    return label[:max_length-3] + '...'


def get_color_by_threshold(value, thresholds, reverse=False):
    """
    Retorna cor baseada em thresholds.

    Args:
        value: Valor numérico
        thresholds: Dict com 'good', 'warning', 'critical'
        reverse: Se True, inverte a lógica (menor é melhor)

    Returns:
        Cor hexadecimal
    """
    if reverse:
        if value <= thresholds['good']:
            return '#06A77D'  # Verde
        elif value <= thresholds['warning']:
            return '#F18F01'  # Laranja
        else:
            return '#C73E1D'  # Vermelho
    else:
        if value >= thresholds['good']:
            return '#06A77D'  # Verde
        elif value >= thresholds['warning']:
            return '#F18F01'  # Laranja
        else:
            return '#C73E1D'  # Vermelho
