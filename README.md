<h1 align="center">Atlas Browser</h1>

<p align="center">
  Navegador Android leve, minimalista e focado em privacidade, feito no Brasil e 100% em português. Baseado em Android WebView, otimizado para fluidez e baixo consumo de memória.
</p>

<p align="center">
  <a href="https://github.com/evrtzz7/AtlasBrowser/releases/latest"><strong>Baixar a versão mais recente (APK)</strong></a>
  ·
  <a href="https://github.com/evrtzz7/AtlasBrowser/releases">Todas as releases</a>
</p>

## Instalação rápida

1. Baixe o APK pela página de [Releases](https://github.com/evrtzz7/AtlasBrowser/releases/latest).
2. Abra o arquivo baixado no aparelho e permita a instalação de fontes desconhecidas, se solicitado.
3. Quem já está na versão **0.3** com assinatura fixa pode instalar novas atualizações diretamente por cima, preservando dados e configurações.
4. Quem vem de uma versão antiga sem assinatura fixa deve desinstalar a versão anterior apenas desta vez antes de instalar a **0.3**.

## Funcionalidades

- **Interface limpa em português**: tela inicial minimalista, barra inferior e barra de status escuras, menu 5×2 flutuante personalizável e configurações traduzidas para o português do Brasil.
- **Fluidez e aceleração de GPU**: aceleração por hardware em todo o app, pré-rasterização na GPU (`offscreenPreRaster`) para rolagem mais suave e uso otimizado de memória de vídeo (`LAYER_TYPE_NONE` na WebView).
- **Gestão inteligente de abas e RAM**: prioridade de renderização focada na aba ativa (`RENDERER_PRIORITY_IMPORTANT`), pausa automática de abas em segundo plano (`RENDERER_PRIORITY_WAIVED`), painel flutuante de abas com menu de toque longo e limpeza preventiva de cache sob pressão de memória.
- **Vídeo em tela cheia e PiP**: suporte a reprodução em tela cheia e modo **Picture-in-Picture (16:9)** ao sair do aplicativo enquanto o vídeo está aberto.
- **Bloqueador de anúncios e privacidade**: filtros integrados, suporte a assinaturas de listas (como AdGuard ES/PT e EasyList), regras personalizadas, scripts de usuário, modo leitor e limpeza granular de dados.
- **Downloads diretos**: modal de confirmação em tema escuro com exibição de tamanho do arquivo, opção de copiar o link e gerenciador de downloads com suporte a pausa e retomada (`Range`).
- **Ferramentas integradas**: leitor de QR Code, detector de mídia/recursos da página, atalhos sincronizados com os Favoritos e seleção/cópia nativa de texto em páginas web.
- **Gestos opcionais**: os gestos de navegação e de vídeo vêm desativados por padrão em instalações limpas e só funcionam quando você ativar nas Configurações, preservando o gesto lateral nativo do Android quando desligados.

## Compatibilidade e requisitos

- Android 8.0 ou superior (`minSdk 26`, `targetSdk 34`).
- Android System WebView atualizado para melhor desempenho, segurança e renderização por GPU.
- Permissão de câmera apenas se você usar o leitor de QR Code integrado.

| Recurso | Android mínimo | Observações |
| --- | --- | --- |
| Navegação, AdBlock, downloads, abas e modo leitor | Android 8 (API 26) | Funciona sobre o Android System WebView instalado no aparelho. |
| Picture-in-Picture (PiP) | Android 8 (API 26) | Ativado ao sair do app com vídeo em tela cheia. |
| Exclusão de gesto lateral do sistema | Android 10 (API 29) | Aplicada somente quando os gestos de borda do Atlas estão ativados nas Configurações. |

## Compilação

O projeto é compilado automaticamente via **GitHub Actions** (workflow `Build Atlas Browser Release APK`) a cada push na branch `main`, gerando o APK assinado de release.

### Via Android Studio / Gradle

Abra a pasta raiz do projeto no Android Studio e execute `./gradlew assembleRelease` (ou `assembleDebug`).

## Contribuições

Sugestões e melhorias de código são bem-vindas via pull request. Consulte a licença antes de redistribuir alterações.

## Licença

Distribuído sob a licença **MIT**. Veja [LICENSE](LICENSE).
