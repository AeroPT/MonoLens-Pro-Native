[English](CAPTURE_MODES_AND_MFSR_GUIDE.md) | [Português (PT)](CAPTURE_MODES_AND_MFSR_GUIDE.pt-PT.md)

# Manual de Utilização: Modos de Captura, Zoom e Vulkan MFSR

Este guia explica como funcionam as distâncias focais físicas e virtuais no **Google Pixel 7** dentro da aplicação, as diferenças de arquitetura entre os modos **ZSL RAW Burst** e **JPEG de Disparo Único**, e como tirar o máximo partido do motor **Vulkan LK-R (Multi-Frame Super-Resolution)** para obter nitidez máxima e ruído mínimo.

---

## 1. Como Funcionam as Lentes e o Zoom no Hardware

O Pixel 7 possui duas câmaras físicas traseiras, enquanto o *pipeline* computacional da aplicação desbloqueia distâncias focais adicionais sem a perda de qualidade típica de um corte digital simples:

* **0.7x (~16 mm):** Lente Ultra Grande Angular física (12 MP, f/2.2, foco fixo). Ideal para arquitetura e paisagens amplas em boa luz.
* **1.0x (~24 mm):** Lente Principal física (sensor Samsung ISOCELL GN1 de 50 MP com saída *binned* de 12.5 MP, f/1.9, Estabilização Ótica [OIS] + Laser AF). Oferece a maior captação de luz e a gama dinâmica mais ampla.
* **1.5x (~36 mm) — Lente Virtual de Rua/Reportagem:** Recorte central no sensor principal. Num disparo único, a área efetiva de amostragem desce para ~5.5 MP. **Com o motor Vulkan MFSR ativo**, o detalhe sub-píxel é reconstruído de volta para alta resolução.
* **2.0x (~48 mm) — Lente Virtual de Retrato/Detalhe:** Recorte central mais fechado no sensor principal, igualmente reconstruído pelo motor multi-frame.

> **Nota Importante sobre o Fluxo RAW:** No Pixel 7, mesmo quando aplicas zoom para `1.5x` ou `2.0x` no visor, a Camera2 HAL entrega a **matriz Bayer RAW integral e sem corte (`4080 × 3072` px)** diretamente do sensor e guarda o enquadramento escolhido nos metadados de corte (`SCALER_CROP_REGION` / etiquetas de *crop* do DNG). Isto permite recuperar o campo de visão completo de 24 mm mais tarde ou processar a área recortada com reconstrução sub-píxel total.

---

## 2. ZSL RAW Burst vs. Modos JPEG: Quando Usar Cada Um e Porque Diferem

Compreender a diferença estrutural entre o **ZSL RAW** e os modos **JPEG / Disparo Único** é fundamental para obter os melhores resultados no terreno:

### Porque Diferem por Baixo do Capô

* **Modos JPEG de Disparo Único (`Fast GPU`, `High-Res GPU`, `Max Sensor`):**
  * **Pipeline:** Captura uma **única exposição** processada pelo ISP (*Image Signal Processor*) do telemóvel num fluxo rasterizado YUV/RGB, sendo depois revelada pelo teu *shader* OpenGL (Curvas, Níveis, emulação de Película).
  * **Comportamento no Zoom:** A `1.5x` ou `2.0x`, a HAL recorta esse *frame* único e aplica um reescalamento espacial padrão antes de chegar ao teu *shader* — ou seja, não é criado detalhe ótico novo e o ruído do sensor é ampliado.
  * **Profundidade de Dados:** Saída de 8 bits por canal (no caso do JPEG). As altas-luzes e sombras profundas ficam fixadas no momento do disparo.

* **ZSL RAW Burst (`Vulkan LK-R`):**
  * **Pipeline:** Armazena continuamente em anel (*ring buffer*) uma rajada de **frames Bayer RAW lineares de 10/16 bits sem processamento**, recolhidos diretamente do sensor *antes* do *demosaicing*, da nitidez artificial (*sharpening*) do ISP ou da redução de ruído espacial destrutiva.
  * **Comportamento no Zoom:** Aproveita a micro-trepidação natural da mão ao longo de 6 *frames* para executar alinhamento sub-píxel e reconstrução do tipo *drizzle* (`Vulkan LK-R`), recuperando o detalhe real de alta frequência perdido nos recortes de `1.5x` ou `2.0x`.
  * **Profundidade de Dados:** Acumulação linear em ponto flutuante de 16 bits (`RGBA16F`), garantindo uma gama dinâmica enorme, sombras limpas e um negativo digital DNG linear a cores a acompanhar a versão a preto e branco.

### Matriz Rápida de Decisão: Qual Modo Escolher?

| Cenário | Modo Recomendado | Porquê |
| :--- | :--- | :--- |
| **Uso de Zoom (`1.5x` / 36mm ou `2.0x` / 48mm)** | **ZSL RAW Burst (Queue)** | Recupera a resolução perdida no corte através da fusão sub-píxel Vulkan (`2× 50MP`). |
| **Fotografia Noturna / Baixa Luz** | **ZSL RAW Burst (Queue)** | O empilhamento de 6 *frames* RAW lineares aumenta o SNR (~2.8x menos ruído de luminância) sem o aspeto lavado do ISP. |
| **Cenas de Alto Contraste / Sombras Extremas** | **ZSL RAW Burst (Queue)** | RAW linear + `ETTR` evita estourar altas-luzes e elimina *banding* nas sombras de 8 bits. |
| **Ação Rápida / Sujeitos em Movimento** | **Fast (Instant GPU)** | Latência de obturador de 0 ms diretamente do *framebuffer* GPU; evita arrastamento entre *frames*. |
| **Disparos Casuais de Dia a `1.0x` (24mm)** | **High-Res GPU** ou **Max Sensor** | Saída JPEG instantânea de *frame* único sem necessidade de fusão posterior na galeria e com menor ocupação de espaço. |
| **Fotografia em Tripé a `1.0x` (Boa Luz)** | **Max Sensor (Camera2)** | Focagem nativa exata e DNG/JPEG de *frame* único sem necessidade de alinhamento multi-frame. |

---

## 3. Visão Geral dos Modos de Captura

Toca no indicador no canto superior esquerdo (ex.: `PRO MAX JPG`) para abrir o menu **CAPTURE MODE**:

1. **Fast (Instant GPU) — 0 ms:**
   * Captura instantânea sem atraso (*zero-lag*) diretamente da textura em tempo real da GPU.
2. **High-Res GPU:**
   * Disparo único de alta resolução processado na GPU com transição suave de pré-visualização.
3. **Max Sensor (Camera2) — 12.5 MP + Bayer RAW:**
   * Resolução máxima do sensor em *frame* único via Camera2 nativa, focagem automática exata, revelação por *shader* GPU e gravação opcional de DNG único (interruptor `B&W + DNG`).
4. **ZSL RAW Burst (Queue) — Vulkan LK-R:**
   * *Buffer* circular contínuo em RAW para disparo imediato e fusão multi-frame diferida na galeria (poupa bateria e evita aquecimento excessivo durante a sessão fotográfica).

---

## 4. Fluxo de Trabalho Passo a Passo (Para Qualidade Máxima)

### Passo A: Na Câmara (Captura)
1. Abre o menu **CAPTURE MODE** (canto superior esquerdo) e seleciona **`ZSL RAW Burst (Queue)`**.
2. Escolhe a distância focal no seletor inferior:
   * **`1.0x` (24 mm)** para planos amplos e ambientais.
   * **`1.5x` (36 mm)** para fotografia de rua clássica com perspetiva natural.
   * **`2.0x` (48 mm)** para enquadramentos fechados e retratos.
3. Ajusta a exposição (toca em **`ETTR`** no topo para expor à direita sem queimar altas-luzes, preservando o máximo de informação nas sombras) e prime o obturador. A captura é instantânea.

### Passo B: Na Galeria (Fusão Vulkan LK-R)
Ao abrir uma rajada em fila na galeria, surge o painel **`QUEUE • 6F`** na parte inferior:

1. **Escolhe a Grelha de Reconstrução:**
   * **`1× (12MP)`:** Seleciona esta opção quando fotografares a **`1.0x` (24 mm)**. O motor alinha os 6 *frames* com precisão sub-píxel e funde-os num ficheiro de 12.5 MP com ruído ultrabaixo e gama dinâmica alargada.
   * **`2× (50MP)`:** Seleciona esta opção **sempre que fotografares a `1.5x` (36 mm) ou `2.0x` (48 mm)**. O motor **Vulkan LK-R** usa os micro-deslocamentos entre os 6 *frames* para reconstruir uma grelha de alta densidade, devolvendo nitidez ótica ao zoom digital.
2. **Executa a Fusão:**
   * Toca no botão amarelo **`Merge RAW (6F)`**. A GPU Mali-G710 executa o registo sub-píxel, a rejeição de movimento local (*anti-ghosting*) e a acumulação linear em poucos instantes.

---

## 5. Exportação e Pós-Processamento

Após a fusão, ficas com dois ficheiros de qualidade máxima prontos a usar:

* **Versão Monocromática (B&W):** Revelada com as tuas Curvas, Níveis e emulação de Película. Toca em **`RE-EDIT`** para ajustar os parâmetros de forma não destrutiva a qualquer momento, ou em **`EXPORT B&W`** para guardar o JPEG final.
* **RAW Linear Fundido (`EXPORT DNG`):** Um negativo digital Bayer DNG a cores com os dados combinados dos 6 *frames*. Envia-o diretamente para o **`SNAPSEED`** ou Lightroom para manipular os canais de cor RGB (por exemplo, simular filtros laranja/vermelho de contraste no céu antes da conversão para P&B) ou puxar sombras profundas sem *banding*.

---

## 6. Dicas Práticas no Terreno

* **Disparos à Mão em Baixa Luz (ex.: 1/15s – 1/17s):** Em `ZSL RAW Burst`, mantém o telemóvel firme durante cerca de meio segundo após tocar no obturador para garantir que os 6 *frames* são capturados sem arrastamento. Se passar um carro ou um peão, os pesos fotométricos *anti-ghosting* recorrem automaticamente apenas ao *frame* base nítido nessa zona.
* **Gestão de Armazenamento:** Os pacotes em fila (`QUEUE`) guardam os *frames* crus temporariamente até serem fundidos. Depois de gerares o teu DNG/JPEG final através de `Merge RAW`, toca em **`DELETE`** nos pacotes em bruto que já não precises para libertar espaço.