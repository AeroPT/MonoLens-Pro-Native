# MonoLens Pro Native — Especificações Técnicas e Funcionais

Aplicação Android nativa para fotografia profissional a preto e branco (**Monochrome**), **concebida e otimizada especificamente para smartphones Google Pixel** (séries Pixel 6 – 11 e posteriores).  
Desenvolvida em **Kotlin**, **Jetpack Compose**, **Camera2 API**, **OpenGL ES 3.0** e **NDK C++20 + Vulkan 1.0 Compute**.  
Zero WebView, zero pontes híbridas e zero overhead de streaming MJPEG.  
Compatível com páginas de memória de **16 KB** (Android 15 / 16) e arquitetura **ARM64**.

> **Dispositivos-Alvo:** Smartphones **Google Pixel** (Camera2 Level-3 multi-lente com `RAW_SENSOR`, Vulkan 1.0 Compute, ARM64; com fallback transparente noutros dispositivos Android 8.0+ compatíveis).  
> **Identificador de Aplicação (Package ID):** `com.monolens.nativepro`  
> **Instalação Paralela:** Coexiste lado a lado com a versão clássica (`com.monolens.pro`).

---

## 1. Arquitetura e Pilha de Tecnologias (Core Stack)

| Componente | Especificação |
|---|---|
| **Linguagem & UI** | Kotlin 2.2.10 + Jetpack Compose (BOM 2024.06.00, Material 3) |
| **Subsistema de Câmara** | Android Camera2 API nativa (Pipeline multi-lente, ZSL RAW Ring Buffer) |
| **Pipeline do Viewfinder** | OpenGL ES 3.0 nativo com shaders GLSL ES customizados |
| **Motor de Super-Resolução** | NDK C++20 + Vulkan 1.0 Compute (LK-R MFSR 1×/2×) |
| **Shaders de Computação** | 7 Compute Shaders GLSL 450 compilados para SPIR-V via `glslc` |
| **Compatibilidade de 16 KB** | Segmentos ELF `PT_LOAD` alinhados a 16384 bytes (`-Wl,-z,max-page-size=16384`) + `useLegacyPackaging = true` |
| **Processamento Offscreen** | FBO com textura `GL_TEXTURE_2D` + EGL Pbuffer 1×1 (suporte até 50 MP) |
| **Armazenamento** | Scoped Storage com `MediaStore` (`DCIM/MonoLensPro`) + galeria privada interna |

---

## 2. Motor de Câmara Camera2 Multi-Lente (`Camera2Controller`)

### 2.1. Viewfinder GPU de Cópia Zero
- Fluxo direto do sensor para `SurfaceTexture` (`GL_TEXTURE_EXTERNAL_OES`) à cadência nativa de fotogramas.
- Correção geométrica em tempo real com matriz de transformação derivada do `SurfaceTexture`, respeitando `SENSOR_ORIENTATION` e rotação do ecrã.
- Espelhamento automático para a câmara frontal (*Front-Facing Camera*).

### 2.2. Gestão de Lentes e Régua de Zoom Logarítmica (`LogarithmicZoomBar`)
- Deteção e comutação dinâmica entre todas as câmaras físicas traseiras e frontais (Ultra-Grande Angular, Grande Angular principal, Teleobjetiva / Periscópio).
- **Régua Logarítmica de Deslize Contínuo:**
  - Controlo horizontal relativo (`pxPerOctave`) sem saltos ao tocar.
  - Paragens magnéticas hápticas (`VibrationEffect`) nos pontos ópticos e de crop do sensor (ex.: `0.7×`, `1×`, `2×`, `5×`, `10×`).
  - Conversão e leitura em distância focal equivalente a **35 mm** a partir do tamanho físico do sensor (`SENSOR_INFO_PHYSICAL_SIZE` e `LENS_INFO_AVAILABLE_FOCAL_LENGTHS`).
  - Toque no texto alterna a escala entre fator de zoom (`×`) e milímetros (`mm`); duplo toque repõe instantaneamente em `1×`.
  - Indicador `DIG` quando o zoom ultrapassa os limites de crop limpo do sensor.

### 2.3. Sistema de Focagem Avançada
- **Três Modos de Focagem:**
  - `AF-C` (*Continuous Picture Autofocus*): focagem contínua automática.
  - `AF-S` (*Single Shot Autofocus*): bloqueio de focagem com gatilho ativo.
  - `MF` (*Manual Focus*): controlo fino da distância focal em dioptrias (`LENS_FOCUS_DISTANCE`, de 0 a 10+ dpt).
- **Toque para Focar (Tap-to-Focus) e Rastreio Visual de Objeto (`VisualObjectTracker`):**
  - Algoritmo de SAD (*Sum of Absolute Differences*) normalizado pela média no plano Y (`160×120`) para bloqueio e tracking.
  - Sincronização via número de frame em `CaptureCallback.onCaptureStarted`.
  - Atualização contínua das regiões `CONTROL_AF_REGIONS` e `CONTROL_AE_REGIONS`.
  - Retículo dinâmico: animado durante a busca de foco, verde esmeralda ao fixar foco nítido.
  - Toque dentro do retículo ativo (~7% do ecrã) liberta o tracking e regressa ao modo `AF-C`.
- **Estabilização Óptica (OIS):** `LENS_OPTICAL_STABILIZATION_MODE_ON` ativado por defeito nos sensores suportados.

### 2.4. Exposição, Fotometria e Bloqueios
- **Modo Auto AE:** Compensação de exposição em passos reais (`±2.0 EV`).
- **Modo Manual Completo:** Controlo direto da velocidade do obturador (`SENSOR_EXPOSURE_TIME`, de 1/8000s até segundos) e sensibilidade ISO (`SENSOR_SENSITIVITY`, de 50 a 6400+).
- **Telemetria ao Vivo:** Leitura em tempo real de Velocidade de Obturação, Sensibilidade ISO e Abertura (*f/stop*).
- **Bloqueio de Exposição (`AE-L`):** Botão de comutação rápida no visor para congelar a exposição.
- **Bloqueio Combinado `AF + AE-L`:** Pressão longa em qualquer ponto do visor bloqueia simultaneamente a focagem e a exposição na área selecionada.

### 2.5. Modo ETTR (Expose To The Right) Inteligente
- Proteção dinâmica de altas luzes em tempo real no modo Auto AE.
- Avalia continuamente o percentil 99 (`p99`) do plano Y e o rácio de recorte de brancos no sensor.
- Ajusta automaticamente o trim de EV (`-2.0 EV` a `+1.0 EV`) para evitar recorte de altas luzes, maximizando a relação sinal-ruído (SNR) nas sombras.
- Ponto vermelho indicador de alerta imediato de recorte no visor.

### 2.6. Modos de Captura
- `FAST`: Captura instantânea FBO na GPU à resolução do visor (latência zero).
- `STREAM_4K`: Captura estática a partir do fluxo de alta resolução em tempo real.
- `SENSOR_MAX`: Captura estática à resolução nativa máxima do sensor JPEG/Bayer com convergência AF/AE.
- `ZSL_RAW`: Buffer circular ZSL (*Zero Shutter Lag*) capturando até 6 fotogramas `RAW_SENSOR` contínuos emparelhados por `SENSOR_TIMESTAMP` com `TotalCaptureResult` para fusão posterior.
- **Formato de Saída:** Comutador entre `JPG P&B` ou `P&B + DNG` (RAW Bayer original via `DngCreator`).

---

## 3. Motor NDK C++20 + Vulkan Compute LK-R MFSR 1×/2× (`cpp/`, `VulkanMfsrEngine.kt`)

### 3.1. Arquitetura de Computação Nativa
- Execução direta nas filas de computação da GPU (ex.: Mali-G710 MP7 no Google Pixel 7).
- Leitura de ficheiros RAW por mapeamento de memória zero-copy (`mmap()`).
- **7 Compute Shaders SPIR-V Otimizados:**
  1. `raw_to_luma.comp`: Descompactação RAW16 para luma quadrática (`W/2 × H/2`) com compressão de variância de ruído de fotões (Anscombe $\sqrt{\cdot}$).
  2. `pyramid_down.comp`: Construção de pirâmide gaussiana de 3 níveis por box-filter 2×2.
  3. `lk_align.comp`: Alinhamento óptico hierárquico coarse-to-fine Lucas-Kanade (LK-R) em blocos de 16×16 quads (32×32 pixels RAW) com inicialização por mediana 3×3, regularização hessiana 2×2 para zonas planas e confiança por desvio absoluto mediano (MAD).
  4. `bayer_accum.comp`: Fusão temporal sub-pixel com interpolação bilinear estrita no mesmo subplano CFA Bayer (preservação total da fase de cor).
  5. `bayer_resolve.comp`: Resolução para buffer linear de 16 bits Bayer (1×) compatível com `DngCreator` do Android.
  6. `mfsr_accum.comp`: Reconstrução Super-Resolution de Bayer para RGB por *splatting* de kernel gaussiano por strips (9-tap em 1×, 16-tap em 2×) ponderado por distância espacial, robustez fotométrica Anscombe e confiança do alinhamento.
  7. `mfsr_resolve.comp`: Aplicação por strip dos ganhos de White Balance, Matriz de Correção de Cor (CCM) e curva tonal sRGB, gerando pixels `RGBA8888`.

### 3.2. Saída Dupla e Eficiência de Memória
- **Escalas Suportadas:** `1×` (12.5 MP limpo, ruído reduzido) e `2×` (50 MP super-resolvido).
- **Saída Dupla Simultânea:** Gera o ficheiro `RAW16` Bayer (1×) calibrado para `.dng` e a imagem final processada de 12.5 MP ou 50 MP.
- **Processamento por Fatias (Strips Adaptativos):** Gravadas diretamente na memória bloqueada do Bitmap (`AndroidBitmap_lockPixels`) com rotação vertical (`0°/90°/180°/270°`) e corte de formato de aspeto inline.
- Pico de memória RAM/VRAM contido abaixo de **~220 MB** mesmo em processamento de 50 MP.
- **Fallback Automático:** Comutação transparente para `KotlinLinearBayerMergeEngine` se o hardware não suportar Vulkan Compute.

---

## 4. Pipeline Gráfico Monocromático OpenGL ES 3.0 (`MonoShaders.kt`, `MonoGlRenderer.kt`, `OffscreenGpuProcessor.kt`)

### 4.1. 8 Filtros Ópticos Clássicos e Especializados a Preto e Branco
1. **Neutro (Neutral):** Resposta pancromática equilibrada para iluminação geral.
2. **Amarelo (Yellow):** Escurece suavemente céus azuis, realça nuvens e tons de pele.
3. **Laranja (Orange):** Aumenta o contraste entre céu e edifícios, atenua neblina.
4. **Vermelho (Red):** Céus dramáticos quase negros, contraste agressivo e arquitetural.
5. **Verde (Green):** Diferencia folhagens em paisagens e confere tons de pele naturais.
6. **Azul (Blue):** Acentua névoa atmosférica e confere aspeto vintage ortocromático.
7. **Hoya R72 (IR):** Simulação de infravermelhos 720nm em tempo real no shader GLSL ES que escurece céus/águas azuis e ilumina a folhagem verde (*Wood Effect*).
8. **High-Key Art:** Estilo Fine-Art com brancos luminosos e etéreos com compressão soft-knee nas altas luzes e pretos profundos.

### 4.2. Curvas Tonais e LUT de 16 Bits (`CurveMath.kt`)
- Tabela de Consulta (LUT) 1D com 1024 entradas em formato RGBA8 (precisão de 16 bits).
- Interpolação cúbica Fritsch-Carlson com preservação estrita de monotonicidade.
- **Parâmetros Controlados em Tempo Real:**
  - Ponto Negro (*Black Point*) e Ponto Branco (*White Point*).
  - Gamma / Meios-Tons (*Mid-tones*) de 0.40 a 2.50.
  - Contraste global de 0% a 200%.
  - Níveis de saída (*Output Levels*) para compressão de sombras e altas luzes.

### 4.3. Textura e Vinheta Analógica
- **Vinheta Óptica Radial:** Escurecimento perimétrico suave e progressivo.
- **Grão de Filme Analógico:** Gerador determinístico não repetitivo, ponderado pela luminância para incidir prioritariamente nos tons médios (sem queimar sombras nem brancos).

### 4.4. Assistências de Focagem e Exposição em Tempo Real (GPU)
- **Focus Peaking (Detetor Sobel):**
  - 5 cores selecionáveis: Verde Esmeralda, Amarelo, Vermelho, Branco e Ciano.
  - Controlo de Sensibilidade de Contraste (*Threshold*: 10% a 100%).
  - Controlo de Visibilidade dos Realces (*Alpha*/Opacidade: 10% a 100%).
- **Zebras de Exposição:**
  - Faixas animadas a 45 graus para deteção imediata de recorte em luminâncias $\ge 96.5\%$.

### 4.5. Formatos de Aspeto Clássicos (Aspect Ratios)
- Formatos: `4:3`, `3:2`, `1:1`, `16:9` e `65:24 XPAN` (Panorâmico Hasselblad).
- Viewport OpenGL com máscaras pretas mate puras (*letterbox* / *pillarbox*).
- Paridade absoluta entre enquadramento no visor, capturas e ficheiros guardados.

### 4.6. Processamento Offscreen de Alta Resolução (`OffscreenGpuProcessor.kt`)
- Arquitetura com Pbuffer 1×1 e Framebuffer Object (FBO) com textura `GL_TEXTURE_2D`.
- Suporta imagens de até 50 MP (8160×6144) sem violar limites `EGL_MAX_PBUFFER_WIDTH`.
- Garante fidelidade visual idêntica ao visor em fotos finais e reedições.

---

## 5. Interface do Utilizador, Sensores e Auxiliares (Jetpack Compose)

### 5.1. Barra Superior HUD (Top HUD)
- Estado do Modo e Formato de Saída (ex.: `ZSL DNG`, `PRO JPG`, `4K`).
- Estado do Modo AF (`AF-C` / `AF-S`).
- Estado das assistências ativas (`PEAK / Z`).
- Indicador de temporizador ativo (`3s` / `10s`).
- Botão de acesso às Definições Rápidas com animação de rotação a 90°.
- Indicador flutuante de captura/processamento sobreposto ao visor sem expandir a barra superior, evitando redimensionamentos ou saltos no enquadramento.
- Margens dinâmicas que respeitam a câmara frontal (*punch-hole*) do ecrã.

### 5.2. Barra Secundária (Sub-HUD)
- Osciloscópio / Histograma recolhível.
- Pílula ETTR com leitura do offset de compensação aplicado em tempo real.
- Telemetria ao vivo da exposição (Shutter · ISO · Abertura).
- Comutador rápido de Bloqueio de Exposição (`AE-L`).

### 5.3. Painel de Definições Rápidas (`QuickSettingsPanel`)
- **Seletor do Motor de Captura:** `FAST`, `4K`, `PRO` (`SENSOR_MAX`), `ZSL RAW`.
- **Seletor de Escala MFSR:** `1× (12MP)` | `2× (50MP)`.
- **Comutador ZSL Auto-Merge:** Ativação da fusão automática com leitura do dispositivo GPU Vulkan.
- **Formato de Saída:** `JPG P&B` ou `P&B + DNG`.
- **Rácio de Aspeto:** `4:3`, `3:2`, `1:1`, `16:9`, `XPAN`.
- **Temporizador Automático:** `OFF`, `3s`, `10s`.
- **Grelhas de Enquadramento:** `OFF`, Regra dos Terços (`3×3`), `4×4`, Proporção Áurea (`PHI`), Diagonais (`DIAG`).
- **Nível Digital de Horizonte:** `OFF`, Barra Clássica, Sony Alpha, Hasselblad X2D.
- **Espessura das Linhas do Nível:** Fina (`Thin`), Média (`Medium`), Grossa (`Bold`).
- **Modo de Osciloscópio:** Desligado, Histograma de Luma (`HIST`), Waveform de Luma (`WAVE`).
- **Azulejos de Ferramentas:** ETTR (*On/Off*), GPS Geotagging, Auto-Exportação, Idioma (`PT/EN`).

### 5.4. Horizonte Artificial de 2 Eixos (`HorizontalLevelView` & `LevelSensor`)
- Leitura a alta frequência (`SENSOR_DELAY_GAME`) combinando acelerómetro e vetor de rotação.
- Mede inclinação lateral (*Roll*) e vertical (*Pitch*) em simultâneo.
- **3 Estilos Visuais:**
  - *Clássico:* barra horizontal de referência com indicador flutuante.
  - *Sony Alpha:* anel central com asas de rotação e barra de pitch.
  - *Hasselblad X2D:* calhas de bolha de nível duplo nas margens inferior e direita do enquadramento.
- Transição para cor verde esmeralda com tolerância de precisão ($\pm 0.75^\circ$).

### 5.5. Osciloscópios de Luminância em Tempo Real (`HistogramView`)
- Histograma de 64 colunas baseado no plano Y pós-LUT.
- Waveform 48×24 orientado ao ecrã com linhas de referência IRE (25%, 50%, 75%) e colunas a vermelho que denunciam áreas com recorte direto no sensor.
- Toque simples expande/recolhe o gráfico; pressão longa alterna entre `HIST` e `WAVE`.

### 5.6. Botão de Disparo Físico de Volume
- Pressionar Volume Up ou Volume Down no visor dispara a câmara silenciosamente com feedback háptico, sem exibir a barra de volume do sistema Android.

### 5.7. Rotação Fluida de Interface
- Rotação suave dos ícones (0°, 90°, 180°, 270°) via `OrientationEventListener` com histerese, mantendo a câmara sempre operacional sem reinicializações de Activity.

---

## 6. Gaveta de Controlos e Receitas de Filme (`ControlsDrawer` & `CurvesEditor`)

- **Separador Curvas:** Editor interativo de curvas splines com arrasto relativo suave, leitura de coordenadas em tempo real, presets e sliders rápidos de Sombras e Contraste.
- **Separador Exposição:** Compensação Auto EV (`±2.0 EV`) ou controlo manual completo de Velocidade de Obturação e ISO.
- **Separador Níveis:** Sliders para Ponto Negro, Ponto Branco, Meios-Tons (Gamma) e Contraste global (duplo toque repõe o valor).
- **Separador Filme:**
  - Comutação instantânea entre os 7 filtros ópticos em vidro P&B (incluindo Hoya R72 IR).
  - Emulações de rolos preto e branco integradas de fábrica e criação/remoção de receitas personalizadas persistidas em `SharedPreferences`.
  - Ajustes deslizantes contínuos para Grão de Filme e Vinheta Óptica.
- **Modo Transparente em Tempo Real:** Ao mover pontos das curvas ou qualquer slider de ajuste, o menu e a barra inferior tornam-se transparentes para permitir avaliar imediatamente o efeito sobre toda a pré-visualização.

---

## 7. Galeria Nativa e Fila Diferida ZSL (`GalleryScreen` & `GalleryEditorSheet`)

### 7.1. Navegador de Fotos
- Grelha de miniaturas de 3 colunas com contagem e cache dedicada.
- Visualizador em ecrã inteiro com `HorizontalPager` fluido, pinch-to-zoom e duplo toque com ampliação de até 5× e navegação por pan.
- Comutador de comparação instantânea "P&B / Original DNG".
- Folha de metadados EXIF detalhada: Modelo, Objetiva, ISO, Shutter, Abertura, Distância Focal em 35mm, Coordenadas GPS formatadas, Parâmetros de Filtro e Escala MFSR.

### 7.2. Fila Diferida de Rajadas ZSL RAW (Burst Queue)
- **Estados de Rajada:** `PENDING` (Pendente), `PROCESSING` (A processar), `READY` (Pronto), `FAILED` (Falhou).
- Painel individual por foto com seletor de escala de fusão `1× (12MP)` ou `2× (50MP)` e botão de processamento individual com percentagem de progresso em tempo real.
- Botão de cabeçalho "Processar Fila (N)" para fusão sequencial de todas as rajadas pendentes.
- Limpeza e recuperação automática dos ficheiros temporários `.raw` (~150 MB por rajada) imediatamente após a fusão bem-sucedida em JPEG e DNG final.

### 7.3. Reedição Não-Destrutiva (`GalleryEditorSheet`)
- Permite abrir qualquer foto já guardada na galeria e alterar filtros, curvas, grão e vinheta.
- Guarda uma nova cópia processada pela GPU mantendo intactos todos os dados EXIF e GPS originais.

### 7.4. Exportação e Partilha Externa
- Exportação individual para a galeria pública do sistema (`DCIM/MonoLensPro`).
- Modo de seleção múltipla para exportação em lote com opção de escolher:
  - "Apenas P&B (JPG)"
  - "Apenas RAW (DNG)"
  - "Ambos (JPG + DNG)"
- **Auto-Exportação:** Guarda automaticamente uma cópia em `DCIM/MonoLensPro` no ato do disparo.
- **Integração Direta com Snapseed:**
  - Envio direto de imagens JPG ou ficheiros DNG para o Snapseed através do `FileProvider` nativo.
- Eliminação em lote com diálogo de confirmação seguro.

---

## 8. Metadados, Armazenamento e Compatibilidade

- **Metadados EXIF Completos:** Gravação de `Make`, `Model`, `Software`, `DateTimeOriginal`, `ISO`, `ExposureTime`, `FNumber`, `FocalLength`, `FocalLengthIn35mmFilm`, `ImageDescription`, `UserComment`, `Orientation` e metadados GPS completos (`Latitude`, `Longitude`, `Altitude`, `Timestamp`).
- **Scoped Storage Android:** Suporte integral de `MediaStore` no Android 10+ (API 29 a 34+).
- **Internacionalização Instantânea (i18n):** Alternância em 1 toque entre Português (`PT`) e Inglês (`EN`).
- **Regras de ProGuard / R8:** Proteção total contra ofuscação das classes de ponte JNI (`VulkanNativeBridge` e `VulkanProgressCallback`).
