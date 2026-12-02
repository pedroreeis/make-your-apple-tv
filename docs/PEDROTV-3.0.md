# PedroTv 3.0 — auditoria da versão 2.0 e o que mudou

18 de novembro de 2026. Pacote `br.com.pedroflix.home`, versionCode 11, versionName 3.0.0.
Mesma chave de assinatura: instala por cima da 2.0 sem apagar dados.

## 1. Auditoria da 2.0 (entrega do GPT)

A 2.0 era conservadora e segura, e manteve boas decisões: Java puro sem Gradle, sem permissão de
internet, catálogo e imagens fora da thread principal, backups validados, ponte de Acessibilidade
que não lê a tela. Mas falhava nos dois objetivos do pedido e tinha defeitos concretos.

### Defeitos encontrados (todos corrigidos)

| # | Onde | Problema | Correção |
|---|---|---|---|
| 1 | `CinematicBackground` | Redesenhava um Canvas de tela cheia (gradiente + 4 montanhas em Path + foto + arte + véu) **a cada quadro** de toda transição. É a principal causa provável do jank medido pela própria 2.0 (24% de quadros lentos, p50 44 ms). | `Backdrop`: camadas compostas pela GPU; transição só muda o alfa de uma camada. Nada é re-rasterizado. |
| 2 | `AppRepository` | Os 5 wallpapers eram PNGs 1920×1080 decodificados em tamanho cheio (4 MB cada) num cache de 8 MB: só cabiam 2, então percorrer o dock **re-decodificava PNGs de 3 MB a cada foco**. A documentação dizia "normalizados para 960×540", o código não fazia isso. | Wallpapers convertidos para JPEG 960×540 (~1 MB decodificado). APK caiu de **7,2 MB para 329 KB**. |
| 3 | `ControlPanel` | Cada submenu fechava a janela e abria **outra janela** (Dialog): flash, dim reanimado e custo de janela a cada clique. | Uma janela com pilha de navegação; páginas entram e saem pela direita (mesmo caminho nos dois sentidos). |
| 4 | `onConfigurationChanged` | Declarava `configChanges` e mesmo assim chamava `recreate()` em toda mudança (inclusive conectar o controle/teclado): a Home inteira era destruída e recarregada. | Recria só se a largura de tela mudar. |
| 5 | `accessibility_service_config.xml` | A ponte assinava `typeWindowStateChanged` do sistema inteiro: o processo era acordado a cada troca de janela de qualquer app, para nada. | Eventos restritos ao próprio pacote; a ponte só filtra teclas. |
| 6 | `.github/workflows/build.yml` | CI quebrado: instalava platform/build-tools 34, mas o build exige 35; publicava `out/tvhome.apk`, que não existe. | SDK 35, artefato `pedrotv-home.apk`, testes de host no CI. |
| 7 | `build.ps1` | Passava cada `.class` como argumento ao `d8.bat` (cmd.exe, limite de 8 KB): com mais classes o build quebra ("não pode abrir o arquivo"). Aconteceu nesta reescrita. | Empacota as classes num jar antes do d8. |
| 8 | Fonte | Arquivos em `src/com/ansub/tvhome/` com `package br.com.pedroflix.home`. | Movidos para `src/br/com/pedroflix/home/`. |
| 9 | `WidgetIntegration` | Host de widgets ouvindo o tempo todo, sem validação em hardware, estranho ao tvOS. | Removido; o host antigo é liberado uma vez na atualização. |
| 10 | Cada foco | `new GradientDrawable` por foco/clique (alocações → GC em 1,9 GB). | Drawables criados uma vez por componente; tiles desenham com `BitmapShader` (sem `clipPath`/stencil por quadro). |

### Onde a 2.0 não atendia ao pedido

- **"Parecer um sistema Apple"**: era um dock de banners dentro de uma caixa translúcida + dois
  botões genéricos ("Aplicativos", "Ajustes") e uma tela de biblioteca separada com busca por teclado.
  Não havia Top Shelf, foco tvOS, materiais, física de mola nem tipografia com tracking por tamanho.
- **Botões físicos Philips**: só a engrenagem era tratada (fixo no código). Netflix, YouTube, cores,
  Guia etc. ficavam "sob responsabilidade do firmware".
- **Debloat/rastreadores/anúncios**: 4 pacotes fixos, nenhuma ação contra rastreamento, nenhum
  ajuste de desempenho do sistema, nenhum diagnóstico de quem consome RAM.

## 2. Interface — tvOS de verdade

- **Top Shelf**: o app focado na fileira de cima toma o topo da tela (arte própria nos 5 apps
  principais; nos demais, um fundo "ambiente" gerado do próprio ícone — reduzido a 12×7 px e
  ampliado com filtro bilinear: um desfoque gratuito, sem custo de GPU).
- **Uma grade contínua** (5 por linha) em vez de dock + biblioteca. Descer rola a página sobre o
  Top Shelf com mola, o Top Shelf escurece; **Voltar** sobe para o topo, como no tvOS.
- **Foco tvOS**: o ícone sobe 10% com mola levemente subamortecida, ganha profundidade (Z),
  um **brilho especular** atravessa o vidro na direção em que o foco veio e a borda superior
  "pega luz". O nome do app aparece só sob o ícone focado.
- **Resposta no aperto**: OK afunda o controle no key-down (não no soltar) e ele volta com mola.
- **Modo de edição (wiggle)**: segure OK num ícone → ele treme; as setas o movem pela grade e os
  vizinhos deslizam para o novo lugar (FLIP, molas X e Y independentes). OK conclui. Tentativa
  proibida (Play Store fora da fileira de cima) → o ícone "nega" com uma sacudida.
- **Central de Controle**: barra lateral com relógio grande, módulos (Wi‑Fi, Bluetooth, Entradas,
  Aparência) e listas no estilo Ajustes do iOS (glifo em quadrado colorido, valor, chevron).
  Foco no padrão tvOS: o item focado fica branco com texto escuro.
- **Notificações em pílula** que descem do topo e voltam pelo mesmo caminho (no lugar de Toast).
- **Motor de molas próprio** (`Spring.java`), parametrizado como o UIKit (amortecimento + resposta),
  interrompível e com preservação de velocidade; ocioso quando parado.
- **Acessibilidade Apple**: Reduzir movimento (mola vira corte; wiggle vira contorno fixo) e
  Reduzir transparência (materiais sólidos). Respeita "remover animações" do sistema.
- **Tipografia**: fonte do sistema, tracking negativo nos títulos grandes, levemente positivo no
  texto pequeno, hierarquia por peso.

Sem logotipos, fontes ou ativos da Apple: é uma interface original inspirada no tvOS.

## 3. Funcionalidade extra: Estúdio do Controle

Qualquer botão do controle Philips que chegue ao Android pode ganhar **duas funções**: um toque e
outra ao **segurar** (a ação de segurar dispara enquanto o botão ainda está pressionado).

- Central → **Estúdio do Controle** → **Aprender novo botão** → aperte o botão (Netflix, YouTube,
  Guia, cores, Fontes…) → escolha a ação do toque → escolha a ação de segurar.
- Ações: qualquer app, qualquer entrada HDMI, Central de Controle, Início, Assistente, Wi‑Fi,
  Bluetooth, Imagem, Som, Configurações, ou **desativar o botão**.
- Atalho direto: Menu sobre um app → **Abrir com um botão do controle**.
- Botões que o firmware envia como `KEYCODE_UNKNOWN` são identificados pelo código de hardware.
- **Nunca** podem ser capturados: setas, OK, Voltar, Início, volume, mudo e energia. Um mapa ruim não
  tem como prender ninguém fora da TV. "Restaurar botões de fábrica" volta ao padrão (engrenagem →
  Central).
- Funciona em qualquer app com a ponte de Acessibilidade ativa; sem ela, só com a Home aberta.
- O mapa entra no backup (formato v2; backups v1 da 2.0 continuam aceitos).

### Arquitetura extensível ("adicionar menus e funcionalidades")

- `Actions.java` é o registro de ações. Uma nova função vira uma string (`pedro:minha-funcao`) com
  um `case` em `intent()` e uma `Choice` em `system()`: aparece automaticamente no Estúdio do
  Controle (pode ir para um botão físico) e pode ser chamada da Central.
- Novo menu na Central: uma linha `page.row(...)`/`page.module(...)` em `LauncherControls.center`
  apontando para um novo `Builder` (página). A navegação, o foco e as transições vêm de graça.

## 4. Otimização da TV: `tools/optimize-tv.ps1`

Somente leitura por padrão. Cada mudança é registrada **antes** de acontecer em
`qa/optimize-journal/*.json` e desfeita com `-Restore`. Nada é desinstalado; dados preservados.

```powershell
# 1. Auditoria: RAM, maiores consumidores (PSS), catálogo presente, HOME, ajustes, ponte
.\tools\optimize-tv.ps1 -Device 192.168.0.20:5555

# 2. Otimizar (pede confirmação por item; -Confirm:$false para aplicar o lote)
.\tools\optimize-tv.ps1 -Device 192.168.0.20:5555 -Apply -Tier recomendado -Tune -PrivateDns adguard

# 3. Desfazer exatamente o que foi feito
.\tools\optimize-tv.ps1 -Device 192.168.0.20:5555 -Restore .\qa\optimize-journal\<arquivo>.json
```

- **Catálogo** (`tools/debloat-catalog.csv`) em três níveis cumulativos: `seguro` (Home Google e
  recomendações, modo ambiente, demo de loja, impressão, Play Games…), `recomendado` (envio de
  feedback/relatórios, consentimento de telemetria, Samba TV/ACR se existir, YouTube Music) e
  `avancado` (Chromecast integrado, Play Filmes — só se você não usa). Só age sobre o que existe.
- **Trava de segurança**: Play Store, Play Services, System UI, Ajustes, teclado, Bluetooth/pareamento,
  entradas de TV, núcleo Philips (`org.droidtv.*`), MediaTek, atualizações, WebView, Assistente e a
  própria PedroTv nunca são tocados. Pacotes de Home só são desativados se a PedroTv já for o HOME.
- **Rastreadores e anúncios**: `-PrivateDns adguard` liga DNS-over-TLS no sistema inteiro
  (`dns.adguard-dns.com`), bloqueando domínios de anúncios/telemetria em todos os apps — opção que
  esta TV não mostra nos menus. Não bloqueia anúncios servidos pelo mesmo domínio do vídeo
  (ex.: anúncios do YouTube).
- **Fluidez**: `-Tune` deixa as animações do sistema em 0,5× (resposta mais imediata) e liga o
  congelamento de apps em cache (Android 11+; reinicie a TV). `-Compile` roda a otimização de
  código dos apps agora.
- Na TV: Central → Desempenho e memória → **Liberar memória agora** encerra processos em segundo
  plano dos apps e informa a diferença medida (não promete ganho que não mediu).

## 5. Validação desta entrega

- Host: `tests/LauncherPolicyTest.java` — 49 asserções (ordem da grade, regra da Play Store,
  mapa de botões, teclas protegidas, serialização) — **passou**.
- Emulador Android 16, 1920×1080, 2 GB (`qa/avd`): APK instalado, Home, rolagem, Central, Estúdio do
  Controle e aprendizado do botão vermelho conferidos por captura de tela (`docs/screens/`).
- O botão de engrenagem **injetado por ADB** no emulador é consumido pelo próprio sistema
  (Android 16 abre os Ajustes) antes do filtro de Acessibilidade; isso não vale para o botão físico
  da Philips, onde a 2.0 já validou que a ponte o recebe. Botões de marca (Netflix/YouTube) ainda
  precisam ser testados no controle real: se o firmware os tratar antes do filtro, o Estúdio
  simplesmente não recebe o botão e nada muda.
- **Não executado na TV**: nenhuma alteração foi feita na Philips nesta entrega (ela não estava
  conectada). O otimizador foi validado em modo auditoria no emulador.

## 6. Resultados

| Verificação | Resultado |
|---|---|
| `LauncherPolicyTest` (host) | **PASS — 49 asserções** |
| `LauncherInstrumentation` (emulador): foco inicial, rolagem ao descer, Voltar ao topo, Menu → opções, Central com página empilhada e Voltar em dois níveis, modo de mover (wiggle) + regra da Play Store, aprendizado do botão vermelho, setas nunca capturadas, botão amarelo mapeado abrindo a Central, preferências, backup inválido rejeitado sem alterar nada, round-trip v2 | **PASS — 20 asserções** |
| `ArtworkInstrumentation` (emulador): 5 artes em 960×540 (≤ 1 MB cada), proporção 5:3 dos ícones, ícone focado elevado | **PASS — 19 asserções** |
| `optimize-tv.ps1` em modo auditoria no emulador | Funciona: RAM, top 15 por PSS, catálogo presente, HOME, ajustes, ponte |
| Tamanho do APK | 7,2 MB → **329 KB** |
| PSS da PedroTv no emulador após navegar | **33,7 MB** (a 2.0 registrou 65–73 MB na Philips; aparelhos diferentes, não é comparação direta) |
| SHA-256 do APK | `152699c8a1c2a6632dcc2b4b9371906e00614f29a8d9c92e5d9deeb4fc1d2ccb` |

O emulador com renderização por software derrubou o próprio `system_server` duas vezes por
sobrecarga (load average > 30; zygote e audioserver). Com `-gpu host` a execução foi estável.
Medidas de fluidez (jank/FPS) precisam ser feitas na Philips: o emulador não é representativo.

## 7. Para validar na TV

```powershell
.\install.ps1 -Device <ip:porta>                       # atualiza por cima da 2.0, mantém dados
.\tools\optimize-tv.ps1 -Device <ip:porta>             # auditoria antes de qualquer mudança
```

1. Botão de engrenagem → Central. Central → Estúdio do Controle → Aprender novo botão → testar Netflix,
   YouTube e as cores. Se um botão não for reconhecido, o firmware o trata antes do Android.
2. Segurar OK num ícone → mover com as setas → OK.
3. Só então, com sua autorização, `-Apply -Tier seguro` (e depois `recomendado`, `-Tune`, `-PrivateDns adguard`).

## 8. Versão 3.1 — wallpapers de volta e Top Shelf com conteúdo dos apps

### Wallpapers

- **Causa do "borrão"**: a 3.0 associava a arte embutida só aos pacotes exatos da TV
  (`com.google.android.youtube.tv` etc.). Qualquer outra versão do app (celular, kids, outra
  marca) caía num fundo feito ampliando um ícone de 12×7 px — o borrão vermelho.
- **Arte por família de app**: YouTube (exceto Music), Netflix, Globoplay, PEDROFLIX e Play Store
  ganham a arte embutida qualquer que seja o pacote.
- **Aurora**: apps sem arte própria ganham um fundo gerado a partir das duas cores dominantes do
  ícone (histograma de matiz ponderado por saturação), desenhado como luz suave sobre uma base
  escura, no estilo dos wallpapers do macOS/iOS. Gradientes radiais com dithering continuam lisos
  em 1080p.

### Top Shelf com conteúdo (os "widgets")

O tvOS não tem widgets: tem o **Top Shelf**, onde o app focado na fileira de cima mostra o próprio
conteúdo. A PedroTv faz o mesmo usando o **contrato oficial do Android TV** para telas iniciais —
os canais de prévia (`TvContract.PreviewPrograms`) e a fileira "Continuar assistindo"
(`WatchNextPrograms`), que YouTube, Netflix, Globoplay e outros publicam para a Home do Google.

- Foque YouTube na fileira de cima: aparecem os vídeos que o app publicou para a Home, com capas.
  **Cima** entra nos cartões, **esquerda/direita** navega, **OK** abre o vídeo direto no app,
  **baixo** ou **Voltar** volta ao ícone. O fundo vira a arte do vídeo focado, com título e
  descrição embaixo. Itens de "continuar assistindo" mostram a barra de progresso.
- Os cartões reaproveitam o mesmo componente dos ícones (elevação, brilho especular, resposta no
  aperto): coisas iguais se comportam igual.
- **Sem conta, sem chave de API, sem raspagem**: é o que o app escolheu publicar para a TV.
- **Permissão**: ler o conteúdo de outros apps exige `READ_EPG_DATA`. A TV pergunta uma vez, na
  primeira vez que você para num app da fileira de cima (ou `.\install.ps1 -GrantContent`).
  Central → Aparência mostra o estado e permite pedir de novo.
- **Rede**: a PedroTv agora declara `INTERNET`, usada **apenas** para baixar as capas: somente
  HTTPS (redirecionamentos para HTTP são recusados), sem cookies nem identificadores, 4 MB por
  imagem, decodificação direto no tamanho da tela (RGB_565) e cache de 8 MB. Tarjas pretas embutidas
  nas capas são cortadas automaticamente. Desligue em Central → Aparência → Conteúdo dos apps.
- **Segurança do deep link**: o intent publicado pelo app é limitado ao próprio pacote que o
  publicou (sem seletor, sem concessão de URI); se for inválido, abre o app.

### Limites honestos

- Depende de o app publicar canais de prévia. O YouTube para Android TV e a Netflix historicamente
  publicam; no Google TV alguns apps passaram a usar outro mecanismo. Se um app não publicar nada,
  o Top Shelf mostra a arte dele (embutida ou Aurora), como antes.
- **Validado no emulador com um provedor simulado** (`tests/android/FakeTvProvider.java`, que
  publica vídeos abertos da Blender Foundation exatamente como o app do YouTube publicaria, com
  capas reais via HTTPS). O OK abriu o vídeo no app do YouTube. Na Philips, o conteúdo real dos
  apps ainda precisa ser conferido.
- Nunca instale o APK de testes numa TV real: ele declara o mesmo provedor do sistema.

### Resultados da 3.1

| Verificação | Resultado |
|---|---|
| `LauncherPolicyTest` (host) | PASS — 49 asserções |
| `LauncherInstrumentation` (emulador), agora com Top Shelf: cima entra no cartão do vídeo publicado, baixo volta ao ícone | **PASS — 23 asserções** |
| `ArtworkInstrumentation`, agora com famílias de wallpaper (YouTube de celular recebe a arte; YouTube Music não) | **PASS — 21 asserções** |
| OK num cartão | Abriu o vídeo no app do YouTube (`watchwhile`), intent limitado ao pacote que publicou |
| APK | 341 KB · SHA-256 `e0c3ee7fb1da324164f4c27078c85fcfaf786f2939bd771a8acc94b430d9c1d4` |

Capturas: `docs/screens/3.1-aurora.png`, `3.1-top-shelf.png`, `3.1-top-shelf-card.png`.
Os testes instrumentados agora se conectam à instância que o sistema relança como HOME, em vez de
esperar uma nova (`startActivitySync` travava quando o sistema chegava primeiro).
