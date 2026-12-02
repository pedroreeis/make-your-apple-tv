# PedroTv 2.0 — implementação e validação

27 de outubro de 2026. Pacote: `br.com.pedroflix.home`, versionCode 9.

## Implementado

- Home real preservada, sem alterar outros pacotes do sistema. A chave de assinatura original foi mantida.
- Dock com até cinco favoritos, Play Store protegida, ordem persistente, menu ao segurar OK e restauração do foco. Ícones reais solicitados em densidade XXXHDPI; a qualidade ainda depende do recurso fornecido pelo app.
- Biblioteca virtualizada com seis colunas, pesquisa local, ordenação, apps ocultos e entradas HDMI descobertas pelo sistema. Atualização por eventos de instalação/remoção.
- Central de controle modal em módulos, com foco separado da Home. Submenus para aparência, rede, Bluetooth, apps, diagnóstico, privacidade e ferramentas. Atalhos abrem configurações reais; não simulam controles privilegiados.
- Três paisagens originais, importação de imagem pelo seletor Android, contexto visual do app e movimento reduzido. Banners pequenos não são ampliados como wallpapers. Nenhuma imagem é baixada automaticamente.
- Fundo e imagens compostos em um único Canvas; cache de imagens limitado a 8 MiB, consulta de apps e carregamento de imagens fora da thread principal. Grade reutiliza células. Sem animação contínua em repouso.
- Widget Android real opcional com autorização do sistema e ciclo de vida do host. Atalhos oficiais aparecem no menu do app somente se fornecidos e se o launcher tiver a permissão de host.
- Backup JSON local validado antes de substituir preferências. Não exporta imagens, widgets, histórico de outros apps ou estado privilegiado.
- Diagnóstico de memória, armazenamento e conectividade; limpeza de cache. Sem permissão INTERNET, analytics ou SDKs publicitários.
- Debloat assistido via configurações do Android. O script separado `debloat-assisted.ps1` é somente leitura por padrão, aceita apenas os quatro pacotes previamente escolhidos, pede confirmação por operação e grava o estado anterior antes de desativar. Não foi executado em modo de alteração nesta entrega.

## Arquitetura preservada

Java e Views nativas, sem novas dependências. `MainActivity` possui o estado visual; `AppRepository` descobre apps e carrega imagens; `LauncherPreferences` possui preferências; `LauncherPolicy` contém regras puras; `TvDesign` concentra tokens; `ControlPanel` e `LauncherControls` separam apresentação e ações; `LocalDocuments` valida arquivos; `WidgetIntegration` gerencia IDs e consentimento.

SharedPreferences foi mantido para compatibilidade com a instalação existente e para não introduzir uma stack Kotlin/Gradle apenas para poucas preferências. Gravações usuais usam `apply`; restauração transacional e IO de documentos ocorrem no executor.

## Compilar e testar no Windows

Requer JDK 17, Android platform 35 e build-tools 35.0.0. A compilação usa targetSdk 34/minSdk 21, como a base existente.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'
.\build.ps1
.\tests\build-instrumentation.ps1
& "$env:JAVA_HOME\bin\javac.exe" -d qa/test-classes src/com/ansub/tvhome/LauncherPolicy.java tests/LauncherPolicyTest.java
& "$env:JAVA_HOME\bin\java.exe" -cp qa/test-classes br.com.pedroflix.home.LauncherPolicyTest
```

APK: `out/pedrotv-home.apk`. O script verifica a assinatura e preserva intermediários em diretórios distintos. `key.jks` deve ser preservado e não versionado. Para uma chave própria, use KEYSTORE e KEYSTORE_PASS.

Em emulador descartável, instale também `qa/instrumentation/tests.apk` e execute:

```powershell
adb -s <emulador> shell am instrument -w br.com.pedroflix.home.tests/br.com.pedroflix.home.LauncherInstrumentation
```

Os testes instrumentados exercitam a Activity real, entrada direcional, foco, painel, Voltar, persistência, rejeição de backup inválido sem mutação e round-trip. Alteram temporariamente uma preferência e a restauram.

## Evidências e limites

- Compilação nativa, assinatura e instalação verificadas. Dez asserções de política passaram. Onze asserções instrumentadas passaram em emulador Android 36 a 1920×1080.
- Atualização instalada na Philips Google TV TA7. HOME e PedroKeyService habilitado/vinculado foram verificados. O usuário confirmou que o botão físico de Ajustes abre a central. Biblioteca, dock e painel foram capturados na TV.
- Amostra anterior à atualização: PSS 86.611 KiB, com a versão antiga em segundo plano. Amostras da nova versão: aproximadamente 65–73 mil KiB (incluindo painel). Estados diferentes: isto não comprova uma redução percentual de RAM.
- Aberturas observadas após instalação: 2.779 ms e 1.277 ms via `am start -W`; não são uma média de startup nem um benchmark controlado.
- As amostras de `gfxinfo` mostraram jank relevante. **60 FPS estáveis não foram atingidos nem certificados.** As leituras de GPU de 4.950 ms são suspeitas e não devem ser tratadas como latência real sem outra ferramenta. A comparação de versões requer o mesmo percurso, cache e carga do sistema.
- Na última amostra, após reset e 16 teclas alternadas no dock com pausas de 150 ms: 236 frames, 57 janky (24,15%), p50 44 ms/p95 61 ms. Não é certificação de desempenho: não houve isolamento completo de carga nem comparação controlada com a versão anterior.
- SHA-256 do APK desta entrega: `F4F76C41C6DF974F425DC5ABC3F83163469CC7A7A34C396F96B2D60C13EAE9C3`.
- Validação prolongada, boot após atualização, resolução 4K nativa, outros fabricantes, seleção de arquivo local, fornecedores de widgets e atalhos continuam sem cobertura completa em hardware real.
- Não há API universal para obter catálogo, sinopses ou Top Shelf de Netflix/YouTube. São usados somente recursos dos apps e integrações publicadas; não há recomendações inventadas.
- Blur de janela só é tentado em API 31+, com suporte informado pelo sistema e mais de 3 GiB de RAM. A Philips usa a alternativa translúcida; esse caminho de blur não foi validado em outro dispositivo.
- Nenhum pacote foi desativado, nenhum reboot foi executado e nenhum ajuste de firewall/rede foi feito nesta atualização.

## Uso e recuperação

Setas movem o foco; OK abre; segurar OK organiza. Aplicativos abre a grade. Voltar retorna à Home ou fecha o painel. O botão de Ajustes depende do serviço opcional de Acessibilidade já autorizado. Teclas dedicadas de apps continuam sob responsabilidade do firmware.

Em outra TV, use Central → Mais ajustes → Escolher tela inicial padrão. Se o fabricante não oferecer esse papel, a PedroTv continua iniciável como app; não desative o launcher original por tentativa.

Para recuperar a Home original da Philips, com ADB conectado, habilite `com.google.android.apps.tv.launcherx` e `com.google.android.tungsten.setupwraith` para o usuário 0 e pressione HOME. O `undo.sh` existente documenta essa recuperação. A cópia `qa/pedrotv-1.0.7-backup.apk` foi preservada; downgrade pode ser recusado pelo Android e não deve ser forçado apagando os dados.

Documentação oficial usada: [janela e blur](https://developer.android.com/reference/android/view/Window), [papel de Home](https://developer.android.com/reference/android/app/role/RoleManager), [host de widgets](https://developer.android.com/develop/ui/views/appwidgets/host).
