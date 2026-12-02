# Auditoria de pacotes da Philips Google TV TA7

Data: 2026-10-19. A auditoria começou somente leitura; quatro alterações foram posteriormente
autorizadas e estão registradas abaixo.

## Estado real

Estes pacotes estão desativados para o usuário principal:

- `com.google.android.apps.tv.launcherx` — Google TV Home.
- `com.google.android.tungsten.setupwraith` — recuperação/configuração do Home Google.
- `com.google.android.apps.tv.dreamx` — modo ambiente/protetor de tela Google TV.
- `com.google.android.play.games` — Google Play Games.
- `com.google.android.youtube.tvmusic` — YouTube Music.
- `com.nathnetwork.xciptv` — XCIPTV.

Google TV Home e SetupWraith são restaurados por `undo.sh`. Os quatro apps adicionais são
restaurados por `restore-disabled-apps.sh` ou `restore-disabled-apps.ps1`. Todos continuam
instalados e com dados preservados.
Nenhum pacote foi removido. Não há
bloqueio de DNS, firewall, modificação de sistema ou remoção de componentes de atualização.

## Preservar

- `com.android.vending` — Play Store, explicitamente solicitada.
- `com.google.android.inputmethod.latin` — teclado Gboard.
- `com.android.bluetooth` e `com.mediatek.autopair` — Bluetooth e pareamento do controle.
- `com.google.android.katniss`, `com.google.android.tv.assistant` — Google Assistente.
- `com.google.android.tv.remote.service` — controle remoto por celular/rede.
- `com.android.tv`, `com.mediatek.tvinput`, `com.mediatek.tv.service`,
  `com.mediatek.wwtv.tvcenter` — TV, HDMI, entradas e teclas globais.
- `org.droidtv`, `org.droidtv.ambisvc` — serviços centrais Philips e Ambilight.
- `com.dolby.android.audio.service` — processamento de áudio.
- `com.android.tv.ota` e `com.easy.oad` — atualização do televisor.
- Google Play Services, System UI, Settings, WebView, rede, mídia e provedores Android.

## Candidatos conservadores — exigem autorização individual

| Pacote | Função provável/confirmada | Estado e impacto esperado |
|---|---|---|
| `com.android.dreams.basic` | Protetores de tela básicos | Baixo risco se nenhum protetor de tela for desejado. |
| `com.android.tv.feedbackconsent` | Consentimento para feedback da TV | Não apareceu entre os maiores processos. Ganho pequeno. |
| `com.google.android.feedback` | Envio de feedback/relatórios Google | Não apareceu entre os maiores processos. Ganho pequeno. |
| `fusion.android.tv.demo` | Demonstração de loja Philips (`RetailDisplayPhilips.apk`) | Baixo valor em uma TV doméstica; não está residente. |
| `br.com.pedroflix.tv.test` | APK de testes instrumentados do PEDROFLIX | Está parado e não iniciado; zero ganho de RAM enquanto parado. |
| `com.android.printspooler` | Impressão Android | Normalmente dispensável em TV; ganho pequeno. |
| `com.amazon.amazonvideo.livingroom` | Prime Video | Somente se o usuário confirmar que não utiliza. |

## Apps do usuário — não tocar sem escolha explícita

SBT+, Bandplay, Disney+, Globoplay, Mercado Play, Spotify, BrowseHere, Google Play
Filmes, PEDROFLIX e YouTube. Estar instalado não significa consumir RAM continuamente; Android
mantém processos recentes em cache e os libera sob pressão.

## Não desativar no primeiro lote

- `org.droidtv.icp` é um pacote Philips persistente. Mesmo usando 7.020 kB PSS, o risco de quebrar
  integração do televisor é maior que o ganho.
- `org.droidtv.candeebug` usa 11.200 kB PSS e está ligado à infraestrutura de diagnóstico da
  Philips. Deve permanecer enquanto depuração Wi-Fi/ADB for necessária.
- `org.droidtv.eum` pode estar relacionado a métricas do fabricante, mas não estava residente;
  a finalidade e dependências não estão confirmadas, portanto não deve ser desativado às cegas.
- `org.droidtv.consentcmpapp` administra consentimento. Removê-lo não equivale a bloquear coleta.
- `com.android.adservices.api`, `com.android.ondevicepersonalization.services` e
  `com.android.federatedcompute.services` pertencem a módulos APEX do Android e não estavam entre
  os processos residentes. O ganho de RAM seria desprezível e o risco de regressão é desnecessário.
- Pacotes `factory`, overlays, setup de hardware e componentes MediaTek podem parecer bloatware,
  mas também controlam imagem, áudio, entradas, controle e recuperação.

## Estratégia segura

Atualização 3.0: o catálogo e o processo seguro agora vivem em `tools/debloat-catalog.csv` e
`tools/optimize-tv.ps1` (auditoria, níveis, registro e reversão). Aplicar apenas um pequeno lote autorizado, usando `pm disable-user --user 0`, registrar cada
pacote e medir memória/boot. Reiniciar e validar Play Store, teclado, Bluetooth, HDMI, Assistente,
Wi-Fi e reprodução. Em qualquer regressão, restaurar com `pm enable --user 0 <pacote>`.
