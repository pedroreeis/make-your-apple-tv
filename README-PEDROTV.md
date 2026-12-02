# PedroTv

Versão atual: **3.1.0** — interface tvOS com Top Shelf de conteúdo dos apps, Estúdio do Controle (botões físicos
personalizáveis) e otimizador ADB reversível. Leia [o que mudou e a auditoria da 2.0](docs/PEDROTV-3.0.md).

```powershell
.\build.ps1 -Java "C:\Program Files\Java\jdk-17"     # gera out/pedrotv-home.apk
.\install.ps1 -Device <ip:porta>                     # instala sem trocar o HOME
.\tools\optimize-tv.ps1 -Device <ip:porta>           # auditoria da TV (somente leitura)
```

Histórico: [2.0](docs/PEDROTV-2.0.md). O texto abaixo registra a versão 1.0.7.

## Histórico da versão 1.0.7

Launcher original e ultraleve para Android/Google TV, derivado do projeto MIT
[`tv-detox`](https://github.com/Ansub/tv-detox). A licença e o crédito do projeto-base
foram preservados em `LICENSE`.

## Princípios

- Java nativo e APIs da plataforma, sem Gradle, bibliotecas, telemetria, anúncios ou rede.
- Uma única Activity HOME e um serviço opcional, mínimo, de Acessibilidade para a tecla
  física de Ajustes; nenhum worker, telemetria ou tarefa de rede em segundo plano.
- Fundo base estático e cenário local opcional dos cinco destaques; animações curtas somente
  ao mover o foco, sem vídeo, rede ou blur em tempo real.
- Interface original PedroTv inspirada na sobriedade e profundidade de tvOS/macOS,
  sem logotipos, fontes ou ativos proprietários da Apple.
- Netflix, PEDROFLIX, YouTube, Globoplay e Play Store em evidência na fileira principal.
- Play Store com card próprio destacado em azul.
- Descoberta automática de apps TV instalados/atualizados, sem lista fixa ou reinicialização.
- Biblioteca vertical em grade de seis colunas, com rolagem automática por foco, seguida das
  entradas HDMI e Ajustes.
- Teclas dedicadas de aplicativos continuam sob responsabilidade do serviço global Philips.
- Teclas padrão de Assistente, Assistente por voz e Pesquisa possuem fallback no launcher.
- Perfil de movimento adaptado pela RAM física: TVs de até 3 GB usam transições menores e mais curtas.
- Cards usam display lists nativas e bordas de foco pré-criadas; não há camadas GPU permanentes
  nem sombra dinâmica por frame.
- Painel lateral PedroTv com Wi‑Fi, Bluetooth, apps, imagem e configurações completas.
- Ponte opcional de Acessibilidade filtra somente a tecla de engrenagem em firmwares que a
  reservam ao launcher original; não recupera conteúdo de janelas nem observa texto da tela.
- Primeiro frame mostra imediatamente o shell visual e o estado “Preparando seus apps”, enquanto
  descoberta de pacotes e banners ocorre após a interface já estar visível.
- Instalação segura: `install.sh` não desativa o launcher original.

## Compilar

Requer Java 17, Android SDK Platform 35 e Build Tools 35.0.0. O app continua
direcionado à API 34 para corresponder à Philips auditada.

```sh
sh build.sh
```

Saída: `out/pedrotv-home.apk`.

## Instalar para validação sem trocar o HOME

```sh
sh install.sh <serial-adb> "com.netflix.ninja,br.com.pedroflix.tv,com.google.android.youtube.tv,com.globo.globotv"
```

No PowerShell do Windows, `install.ps1` preserva automaticamente o PedroKeyService se ele já
estava habilitado antes da atualização:

```powershell
.\install.ps1 -Device <ip:porta> -Adb <caminho-para-adb.exe>
```

A troca do HOME e qualquer desativação devem ser realizadas em uma etapa separada,
após aprovação explícita e com o comando de reversão já registrado.

## Estado validado na Philips Google TV TA7

- PedroTv 1.0.7 (`versionCode 8`) resolve como HOME, inicia automaticamente após boot e
  permanece em foco após pressões repetidas da tecla Home.
- O firmware exige que Google TV Home e SetupWraith sejam desativados para o usuário 0, sem
  desinstalação ou limpeza de dados; ambos continuam presentes e reversíveis.
- Desativar SetupWraith reinicia o transporte de depuração sem fio. A interface PedroTv assume
  o HOME, mas uma nova porta ADB precisa ser habilitada nas configurações para validação remota.
- Play Store, PEDROFLIX, Netflix, YouTube, Globoplay, HDMI e Assistant foram validados.
- O botão físico de Ajustes nesta Philips requer habilitar o serviço opcional
  `br.com.pedroflix.home/.PedroKeyService`; isso deve ser feito somente após consentimento
  explícito do usuário por se tratar de uma configuração de Acessibilidade.
- O serviço foi validado com o botão físico: abre o painel lateral, aceita direcional e fecha
  com Voltar. Após reinício ele permaneceu habilitado, vinculado e sem crashes.
- O serviço não recupera conteúdo de janelas, não lê texto e filtra somente as teclas
  `KEYCODE_SETTINGS` e `KEYCODE_NOTIFICATION`.
- A 1.0.5 separa a Home e o painel em camadas determinísticas: cards reconstruídos não passam
  mais à frente dos Ajustes, nem podem roubar seu foco na primeira abertura.
- Os cards não mantêm texturas GPU dedicadas. Escala, deslocamento, legenda e halo duplo usam
  propriedades de renderização curtas e ficam completamente ociosos quando o foco para.
- Medição da 1.0.5 após navegação: `75.050 kB PSS`, `149.624 kB RSS`, `13.044 kB` gráficos,
  CPU instantânea ociosa em `0%` e `734.952 kB` disponíveis no sistema. O contador `gfxinfo`
  da plataforma MediaTek apresentou dados de GPU inválidos e não foi usado para alegar FPS.
- A 1.0.6 adiciona um top shelf para Netflix, PEDROFLIX, YouTube, Globoplay e Play Store. O
  banner local do app assume o cenário, a fileira desce e a biblioteca fica parcialmente visível.
- As cinco artes são normalizadas uma vez para `960x540 RGB_565` (aproximadamente 5 MB no total).
  Uma única superfície é reutilizada; a suavização da troca usa um véu de cor sólida, não duas
  imagens de tela inteira.
- Em um ensaio de inicialização fria foram medidos `86.920 kB PSS`; depois de percorrer o top
  shelf e entrar na grade, `75.537 kB PSS`, CPU instantânea ociosa em `0%` e `688.500 kB`
  disponíveis no sistema. Esses valores são fotografias do momento e variam com os caches da TV.
- A 1.0.7 adiciona um viewport com recorte explícito no canvas para impedir que linhas roladas da
  grade atravessem visualmente o top shelf em firmwares MediaTek. As linhas são assentadas em
  limites exatos e reservam margem para o halo de foco. Os instaladores também preservam o
  PedroKeyService quando ele já estava habilitado pelo usuário antes de uma atualização.
- Novos aplicativos com activity TV/Launcher são descobertos automaticamente ao instalar,
  atualizar ou remover pacotes.

APK validado: `out/pedrotv-home.apk` (37.507 bytes).

SHA-256: `5B0712DD54C52EB731B9556C6EE464F23625277501A8187130026156CCF8FC2E`.

Para restaurar o Google TV Home sem remover a PedroTv:

```sh
sh undo.sh <serial-adb-ou-ip:porta>
```

Para restaurar modo ambiente, Play Games, YouTube Music e XCIPTV:

```sh
sh restore-disabled-apps.sh <serial-adb-ou-ip:porta>
```

No PowerShell do Windows:

```powershell
.\restore-disabled-apps.ps1 -Device <ip:porta> -Adb <caminho-para-adb.exe>
```
