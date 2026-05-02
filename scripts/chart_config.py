"""
Configurações centralizadas para geração de gráficos.

Módulo contendo constantes, paletas de cores, e configurações
para garantir consistência visual em todos os gráficos gerados.
"""

# ==============================================================================
# PALETA DE CORES
# ==============================================================================

# Cores principais (Material Design inspirado)
COLORS = {
    'primary': '#2E86AB',      # Azul principal
    'success': '#06A77D',      # Verde (sucesso)
    'warning': '#F18F01',      # Laranja (alerta)
    'danger': '#C73E1D',       # Vermelho (erro)
    'neutral': '#6C757D',      # Cinza
    'accent': '#8338EC',       # Roxo (destaque)
    'info': '#00B4D8',         # Azul claro (informação)
}

# Paleta colorblind-friendly (Tableau 10)
COLORBLIND_PALETTE = [
    '#006BA4',  # Azul
    '#FF800E',  # Laranja
    '#ABABAB',  # Cinza
    '#595959',  # Cinza escuro
    '#5F9ED1',  # Azul claro
    '#C85200',  # Laranja escuro
    '#898989',  # Cinza médio
    '#A2C8EC',  # Azul muito claro
    '#FFBC79',  # Laranja claro
    '#CFCFCF',  # Cinza muito claro
]

# Paleta para status HTTP
HTTP_STATUS_COLORS = {
    '2xx': '#06A77D',  # Verde (sucesso)
    '3xx': '#00B4D8',  # Azul (redirecionamento)
    '4xx': '#F18F01',  # Laranja (erro cliente)
    '5xx': '#C73E1D',  # Vermelho (erro servidor)
    'other': '#6C757D',  # Cinza (outros)
}

# Paleta para métricas de performance
PERFORMANCE_COLORS = {
    'mean': '#2E86AB',
    'min': '#06A77D',
    'max': '#C73E1D',
    'p50': '#00B4D8',
    'p95': '#F18F01',
    'p99': '#8338EC',
}

# Paleta para comandos CQRS (semântica)
CQRS_COMMAND_COLORS = {
    'solicitar': '#2E86AB',    # Azul (início)
    'ajustar': '#F18F01',      # Laranja (modificação)
    'confirmar': '#00B4D8',    # Azul claro (confirmação)
    'cancelar': '#C73E1D',     # Vermelho (cancelamento)
    'ocorrencia': '#8338EC',   # Roxo (evento)
    'finalizar': '#06A77D',    # Verde (conclusão)
}

# Paleta para tipos de requisição
REQUEST_TYPE_COLORS = {
    'cqrs': '#2E86AB',         # Azul
    'entity-create': '#06A77D', # Verde
}

# ==============================================================================
# CONFIGURAÇÕES DE RESOLUÇÃO E TAMANHO
# ==============================================================================

# DPI (dots per inch) para diferentes contextos
DPI_SETTINGS = {
    'screen': 150,         # Visualização em tela
    'publication': 300,    # Publicação científica (mínimo)
    'print': 600,          # Impressão de alta qualidade
}

# DPI padrão para todos os gráficos
DEFAULT_DPI = DPI_SETTINGS['publication']

# Presets de tamanho de figura (em inches)
FIGSIZE_PRESETS = {
    'standard': (10, 6),        # Gráfico padrão
    'wide': (14, 6),            # Gráfico largo (timelines)
    'tall': (10, 12),           # Gráfico alto (múltiplos subplots verticais)
    'dashboard': (16, 10),      # Dashboard executivo
    'square': (8, 8),           # Gráfico quadrado (pizza, scatter)
    'compact': (8, 5),          # Gráfico compacto
    'large': (14, 10),          # Gráfico grande
}

# ==============================================================================
# TIPOGRAFIA
# ==============================================================================

FONTS = {
    'title': {
        'size': 14,
        'weight': 'bold',
        'color': '#2C3E50',
    },
    'subtitle': {
        'size': 12,
        'weight': 'normal',
        'color': '#34495E',
    },
    'label': {
        'size': 11,
        'weight': 'normal',
        'color': '#34495E',
    },
    'annotation': {
        'size': 9,
        'weight': 'normal',
        'style': 'italic',
        'color': '#7F8C8D',
    },
    'legend': {
        'size': 10,
        'weight': 'normal',
    },
    'tick': {
        'size': 9,
        'color': '#34495E',
    },
}

# ==============================================================================
# ESTILOS VISUAIS
# ==============================================================================

# Grid
GRID_CONFIG = {
    'alpha': 0.3,
    'color': '#E0E0E0',
    'linestyle': '-',
    'linewidth': 0.5,
    'which': 'major',
}

# Spines (bordas dos gráficos)
SPINE_CONFIG = {
    'visible': ['left', 'bottom'],  # Apenas esquerda e embaixo
    'color': '#34495E',
    'linewidth': 1.0,
}

# Markers (pontos em gráficos de linha)
MARKER_CONFIG = {
    'size': 6,
    'edgewidth': 0.5,
    'edgecolor': 'black',
}

# Lines (linhas em gráficos)
LINE_CONFIG = {
    'width': 2.0,
    'alpha': 0.8,
}

# Bars (barras em gráficos)
BAR_CONFIG = {
    'edgecolor': 'black',
    'linewidth': 0.8,
    'alpha': 0.85,
}

# Fills (áreas preenchidas)
FILL_CONFIG = {
    'alpha': 0.2,
}

# ==============================================================================
# FORMATOS DE EXPORTAÇÃO
# ==============================================================================

EXPORT_FORMATS = ['png', 'pdf']  # PNG para preview, PDF para publicação

# Configurações de salvamento
SAVEFIG_CONFIG = {
    'dpi': DEFAULT_DPI,
    'bbox_inches': 'tight',
    'facecolor': 'white',
    'edgecolor': 'none',
}

# ==============================================================================
# LIMITES E THRESHOLDS
# ==============================================================================

# Limites para categorização de métricas
THRESHOLDS = {
    'latency': {
        'good': 50,      # ms
        'warning': 200,  # ms
        'critical': 500, # ms
    },
    'cpu': {
        'good': 50,      # %
        'warning': 70,   # %
        'critical': 90,  # %
    },
    'memory': {
        'good': 60,      # %
        'warning': 80,   # %
        'critical': 95,  # %
    },
    'success_rate': {
        'good': 99.0,    # %
        'warning': 95.0, # %
        'critical': 90.0,# %
    },
}

# ==============================================================================
# LABELS E TEXTOS PADRÃO
# ==============================================================================

LABELS = {
    'pt_br': {
        'time': 'Tempo',
        'latency': 'Latência (ms)',
        'cpu': 'CPU (%)',
        'memory': 'Memória (MiB)',
        'pods': 'Número de Pods',
        'requests': 'Requisições',
        'request_rate': 'Taxa de Requisições (req/min)',
        'phase': 'Fase',
        'deployment': 'Deployment',
        'service': 'Serviço',
        'status': 'Status HTTP',
        'count': 'Quantidade',
        'success': 'Sucesso',
        'error': 'Erro',
        'mean': 'Média',
        'min': 'Mínimo',
        'max': 'Máximo',
        'p50': 'p50 (Mediana)',
        'p95': 'p95',
        'p99': 'p99',
    }
}

# ==============================================================================
# CONFIGURAÇÕES DO TEMA SEABORN
# ==============================================================================

SEABORN_STYLE = 'whitegrid'
SEABORN_CONTEXT = 'notebook'  # ou 'paper', 'talk', 'poster'
SEABORN_PALETTE = 'colorblind'  # Paleta padrão colorblind-friendly
