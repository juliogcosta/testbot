# Geração Automática de Gráficos de Timeline

Script Python para gerar gráficos estáticos (PNG) a partir dos dados CSV exportados durante execuções de timeline.

## 📋 Pré-requisitos

```bash
pip install pandas matplotlib seaborn numpy
```

## 🚀 Uso

### Gerar gráficos para uma timeline específica

```bash
python3 scripts/generate-charts.py <timelineId>
```

**Exemplo:**
```bash
python3 scripts/generate-charts.py b3cc86d7
```

### Gerar gráficos para todas as timelines

```bash
python3 scripts/generate-all-charts.sh
```

## 📊 Gráficos Gerados

### Cluster Metrics (6 gráficos)

1. **`cluster_cpu_by_deployment.png`**
   - CPU por deployment ao longo do tempo
   - Múltiplas linhas (uma por deployment)
   - Marca transições de fase

2. **`cluster_memory_by_deployment.png`**
   - Memória por deployment ao longo do tempo
   - Múltiplas linhas (uma por deployment)

3. **`cluster_pods_by_deployment.png`**
   - Número de pods (current replicas) por deployment
   - Evolução ao longo do tempo

4. **`cluster_hpa_metrics.png`**
   - 2 subgráficos:
     - HPA CPU Atual vs Target
     - HPA Replicas Atuais vs Desired

5. **`cluster_total_pods.png`**
   - Total de pods ativos ao longo do tempo
   - Área preenchida

6. **`cluster_pod_restarts.png`**
   - Top 20 pods com mais restarts
   - Barras horizontais coloridas por severidade

### HTTP Metrics (4 gráficos por serviço)

Para cada serviço (maestro, persistence-q, persistence-crs, exp-robot):

1. **`{service}_status_distribution.png`**
   - Distribuição de status HTTP (200, 400, 500, etc.)
   - Barras coloridas por faixa de status
   - Verde (2xx), Laranja (4xx), Vermelho (5xx)

2. **`{service}_success_vs_error.png`**
   - Pizza: Sucesso (2xx) vs Erro (4xx/5xx)
   - Percentuais exibidos

3. **`{service}_latency_timeline.png`**
   - Latência ao longo do tempo
   - Scatter plot colorido por status HTTP
   - Linha de tendência (EWMA α=0.2)

4. **`{service}_size_metrics.png`**
   - Tamanho de requisição e resposta (bytes)
   - Linhas de dados brutos + EWMA

**Gráficos adicionais (Maestro):**

5. **`maestro_exception_types.png`**
   - Pizza com tipos de exceções
   - Verde para "Sem Exceção", Vermelho para exceções

## 📁 Estrutura de Saída

```
results/<timelineId>/
├── charts/
│   ├── cluster_cpu_by_deployment.png
│   ├── cluster_memory_by_deployment.png
│   ├── cluster_pods_by_deployment.png
│   ├── cluster_hpa_metrics.png
│   ├── cluster_total_pods.png
│   ├── cluster_pod_restarts.png
│   ├── maestro_status_distribution.png
│   ├── maestro_success_vs_error.png
│   ├── maestro_latency_timeline.png
│   ├── maestro_size_metrics.png
│   ├── persistence-crs_status_distribution.png
│   ├── persistence-crs_success_vs_error.png
│   ├── persistence-crs_latency_timeline.png
│   ├── persistence-crs_size_metrics.png
│   ├── persistence-q_status_distribution.png
│   ├── persistence-q_success_vs_error.png
│   ├── persistence-q_latency_timeline.png
│   ├── persistence-q_size_metrics.png
│   ├── exp-robot_status_distribution.png
│   ├── exp-robot_success_vs_error.png
│   ├── exp-robot_latency_timeline.png
│   └── exp-robot_size_metrics.png
├── cluster-metrics/
│   ├── *_deployment-metrics.csv
│   ├── *_pod-metrics.csv
│   └── *_request-rate.csv
└── http-metrics/
    ├── maestro-http-metrics.csv
    ├── persistence-crs-http-metrics.csv
    ├── persistence-q-http-metrics.csv
    └── exp-robot-http-requests.csv
```

## 🎨 Características dos Gráficos

- **Resolução:** 150 DPI (alta qualidade para documentação)
- **Formato:** PNG com fundo branco
- **Estilo:** Seaborn whitegrid (profissional)
- **Tamanho:** ~14x6 polegadas (gráficos de linha), 10x8 (pizza)
- **Cores:** Palette consistente com dashboards HTML
- **Marcação de Fases:** Linhas verticais tracejadas em rosa (#E91E63)

## 🔍 Exemplos de Uso

### Gerar apenas para uma timeline recente

```bash
# Listar timelines disponíveis
ls -1 results/

# Gerar gráficos
python3 scripts/generate-charts.py adde125f
```

### Visualizar gráficos gerados

```bash
# Abrir diretório de charts
xdg-open results/adde125f/charts/

# Ou listar arquivos
ls -lh results/adde125f/charts/
```

### Integração com análise de dados

```python
# Em Jupyter Notebook
from IPython.display import Image, display

timeline_id = "b3cc86d7"

# Exibir gráfico de CPU
display(Image(f"results/{timeline_id}/charts/cluster_cpu_by_deployment.png"))

# Exibir todos os gráficos de cluster
import glob
for chart in sorted(glob.glob(f"results/{timeline_id}/charts/cluster_*.png")):
    print(f"\n{chart}")
    display(Image(chart))
```

## 📈 Equivalência com Dashboards HTML

Os gráficos gerados são **equivalentes** aos exibidos nos dashboards HTML:

| Dashboard HTML | Gráficos PNG |
|----------------|--------------|
| `cluster-monitoring.html` | `cluster_*.png` (6 gráficos) |
| `maestro-metrics.html` | `maestro_*.png` (4-5 gráficos) |
| `persistence-crs-metrics.html` | `persistence-crs_*.png` (4 gráficos) |
| `persistence-q-metrics.html` | `persistence-q_*.png` (4 gráficos) |

**Vantagens dos gráficos PNG:**

✅ Podem ser incluídos em documentos (LaTeX, Word, Markdown)
✅ Compartilháveis sem servidor rodando
✅ Ideais para relatórios e apresentações
✅ Análise offline de resultados históricos
✅ Controle de versão (git) de resultados visuais

## 🛠️ Troubleshooting

### Erro: "Diretório não encontrado"

```bash
# Listar timelines disponíveis
ls -1 results/

# Usar apenas o prefixo (primeiros 8 caracteres do UUID)
python3 scripts/generate-charts.py b3cc86d7
```

### Aviso: "Nenhum dado válido"

Alguns CSVs podem estar vazios ou malformados. O script pula automaticamente e gera os gráficos possíveis.

### Dependências faltando

```bash
# Ubuntu/Debian
sudo apt-get install python3-pip python3-dev

# Instalar bibliotecas
pip3 install --user pandas matplotlib seaborn numpy
```

## 📝 Notas

- **Filtro Automático:** CSVs já estão filtrados por timeline (correção implementada)
- **Performance:** ~5-10 segundos por timeline (22 gráficos)
- **Tamanho:** ~3-5 MB por timeline (22 gráficos PNG)
- **Thread-Safe:** Pode rodar múltiplas instâncias em paralelo para timelines diferentes

## 🔗 Referências

- **Script:** `/home/julio/Codes/YC/yc-platform-v3/exp-robot/scripts/generate-charts.py`
- **Dashboards HTML:** `src/main/resources/static/dashboard/*.html`
- **Dados CSV:** `results/<timelineId>/cluster-metrics/` e `results/<timelineId>/http-metrics/`
