# Paleta de cores — e-look

Paleta oficial do aplicativo e-look. A identidade foge do azul tradicional e transmite **tecnologia, privacidade e segurança** por meio do contraste entre roxo profundo e verde-menta.

## 1. Tokens de cor

| Token | Nome | Hex | Uso principal |
| --- | --- | --- | --- |
| `primary` | Violeta Elétrico | `#7C3AED` | Ação principal, botões primários, links, foco/seleção, elementos interativos de destaque. |
| `secondary` | Menta Neon | `#2DD4BF` | Status de proteção ativa, indicador de bloqueio aplicado, badges positivos, ícones de sucesso/confirmação. |
| `background` | Obsidiana Roxa | `#0F0A1F` | Fundo principal da aplicação (base do dark mode). |
| `surface` | Ameixa Escura | `#1E1633` | Cards, menus, sheets, barras, campos e contêineres elevados sobre o fundo. |
| `textPrimary` | Branco Puro | `#FFFFFF` | Texto principal, títulos e conteúdo de alta ênfase. |
| `textSecondary` | Lavanda Acinzentado | `#A79EB8` | Texto secundário, legendas, descrições, metadados e ícones de menor ênfase. |

## 2. Diretrizes de uso

### Primária (`#7C3AED`)
- Usar para o CTA principal (ex.: ativar/desativar proteção, confirmar ações).
- Texto/ícone sobre botão primário: `#FFFFFF`.
- Evitar usar como cor de texto longo sobre `background`/`surface`; o contraste (~3.0–3.4:1) é adequado para componentes grandes, ícones e bordas, mas não para corpo de texto pequeno.

### Secundária (`#2DD4BF`)
- Usar para comunicar estado "protegido/ativo" e eventos de bloqueio bem-sucedido (ex.: badge "Bloqueado", contador de bloqueios, indicador de VPN ativa).
- Texto/ícone sobre fundo menta: preferir `#0F0A1F` ou `#1E1633` para garantir legibilidade.
- Não usar como texto sobre `background`/`surface` em parágrafos; reservar para badges, ícones, estados e elementos gráficos.

### Fundos (`#0F0A1F` e `#1E1633`)
- `background` é a camada base; `surface` é a camada elevada.
- Manter hierarquia visual por elevação/superfície, não por excesso de bordas.
- Bordas/divisores (quando necessários): usar `#A79EB8` com baixa opacidade (ex.: 16%–24%) para não competir com o conteúdo.

### Texto (`#FFFFFF` e `#A79EB8`)
- `textPrimary` para títulos, valores importantes e conteúdo principal.
- `textSecondary` para apoio contextual (horário, domínio secundário, rótulos, estados vazios).
- Não usar `textSecondary` para informações críticas ou únicas.

## 3. Estados e semântica

| Estado | Cor | Exemplo |
| --- | --- | --- |
| Ação principal | `primary` | Botão "Ativar proteção" |
| Proteção ativa / bloqueado | `secondary` | Badge "Protegido", item bloqueado no log |
| Permitido / neutro | `textSecondary` | Item permitido no log |
| Erro / alerta destrutivo | Definir token de erro na implementação* | Falha de VPN, permissão negada |
| Desabilitado | Cor base com opacidade reduzida (ex.: 38%–48%) | Botão indisponível |

\* A paleta atual não define uma cor de erro/aviso. Na implementação, reservar tokens semânticos (`error`, `warning`) compatíveis com o dark mode e validar contraste antes de uso.

## 4. Acessibilidade e contraste

Combinações validadas (WCAG, contraste aproximado):

| Combinação | Contraste | Uso recomendado |
| --- | ---: | --- |
| Branco `#FFFFFF` sobre Obsidiana `#0F0A1F` | 19.38:1 | Texto principal (AAA) |
| Branco `#FFFFFF` sobre Ameixa `#1E1633` | 17.24:1 | Texto em cards (AAA) |
| Lavanda `#A79EB8` sobre Obsidiana `#0F0A1F` | 7.59:1 | Texto secundário (AAA) |
| Lavanda `#A79EB8` sobre Ameixa `#1E1633` | 6.75:1 | Texto secundário em cards (AA/AAA) |
| Branco `#FFFFFF` sobre Violeta `#7C3AED` | 5.70:1 | Texto em botão primário (AA) |
| Menta `#2DD4BF` sobre Obsidiana `#0F0A1F` | 10.41:1 | Ícones/badges de destaque (AAA) |
| Menta `#2DD4BF` sobre Ameixa `#1E1633` | 9.26:1 | Ícones/badges em cards (AAA) |
| Obsidiana `#0F0A1F` sobre Menta `#2DD4BF` | 10.41:1 | Texto em badge menta (AAA) |

Regras:
- Texto normal: mínimo **4.5:1** (WCAG AA).
- Texto grande/componentes gráficos: mínimo **3:1**.
- Não usar `primary` como cor de texto pequeno sobre fundos escuros.

## 5. Referência de implementação (Flutter)

Sugestão de mapeamento para `ColorScheme` dark:

```dart
const colorScheme = ColorScheme.dark(
  primary: Color(0xFF7C3AED),
  onPrimary: Color(0xFFFFFFFF),
  secondary: Color(0xFF2DD4BF),
  onSecondary: Color(0xFF0F0A1F),
  surface: Color(0xFF1E1633),
  onSurface: Color(0xFFFFFFFF),
  onSurfaceVariant: Color(0xFFA79EB8),
  outline: Color(0x3DA79EB8), // lavanda 24%
);

const scaffoldBackgroundColor = Color(0xFF0F0A1F);
```

> Os valores acima são um ponto de partida. Ao implementar o tema, validar os componentes reais (botões, chips, campos, snackbar, estados de foco) quanto a contraste e consistência.
