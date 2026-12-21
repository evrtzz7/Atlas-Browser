<h1 align="center">Atlas Browser</h1>

<p align="center">
  Navegador Android leve, minimalista e focado em privacidade, feito no Brasil e 100% em português. Baseado no motor WebView do Android, otimizado para fluidez e baixo consumo de memória.
</p>

<p align="center">
  <a href="https://github.com/evrtzz7/AtlasBrowser/releases/latest"><strong>Baixar a versão mais recente (APK)</strong></a>
  ·
  <a href="https://github.com/evrtzz7/AtlasBrowser/releases">Todas as versões</a>
</p>

## Instalação rápida

1. Baixe o APK pela página de [Versões](https://github.com/evrtzz7/AtlasBrowser/releases/latest).
2. Abra o arquivo baixado no aparelho e permita a instalação de fontes desconhecidas, se solicitado.
3. Quem já está na versão **0.3** com assinatura fixa pode instalar novas atualizações diretamente por cima, preservando dados e configurações.
4. Quem vem de uma versão antiga sem assinatura fixa deve desinstalar a versão anterior apenas desta vez antes de instalar a **0.3**.

## Funcionalidades

- **Interface limpa em português**: tela inicial minimalista, barra inferior e barra de status escuras, menu 5×2 flutuante personalizável e configurações inteiras em português do Brasil.
- **Fluidez e aceleração de GPU**: aceleração gráfica ativada em todo o aplicativo, pré-carregamento de imagem na GPU para rolagem mais suave e uso controlado de memória de vídeo na visualização das páginas.
- **Gestão inteligente de abas e RAM**: prioridade de processamento focada na aba aberta, pausa automática das abas em segundo plano, painel flutuante de abas com menu de toque longo e limpeza preventiva de cache quando falta memória.
- **Vídeo em tela cheia e janela flutuante**: reprodução em tela cheia e modo de janela flutuante (16:9) ao sair do aplicativo com o vídeo aberto.
- **Bloqueador de anúncios e privacidade**: filtros integrados, suporte a assinaturas de listas (como AdGuard ES/PT e EasyList), regras personalizadas, scripts de usuário, modo leitor e limpeza detalhada de dados.
- **Downloads diretos**: janela de confirmação em tema escuro com tamanho do arquivo, opção de copiar o endereço e gerenciador com pausa e retomada.
- **Ferramentas integradas**: leitor de QR Code, detector de mídia e recursos da página, atalhos sincronizados com os Favoritos e seleção e cópia nativa de texto nas páginas.
- **Gestos opcionais**: os gestos de navegação e de vídeo vêm desativados por padrão em instalações limpas e só funcionam quando você ativar nas Configurações, preservando o gesto lateral nativo do Android quando desligados.

## Compatibilidade e requisitos

- Android 8.0 ou superior (API 26 até API 34).
- WebView do sistema Android atualizado para melhor desempenho, segurança e renderização gráfica.
- Permissão de câmera apenas se você usar o leitor de QR Code integrado.

| Recurso | Android mínimo | Observações |
| --- | --- | --- |
| Navegação, bloqueador de anúncios, downloads, abas e modo leitor | Android 8 (API 26) | Funciona sobre o WebView instalado no aparelho. |
| Janela flutuante de vídeo | Android 8 (API 26) | Ativada ao sair do aplicativo com vídeo em tela cheia. |
| Liberação do gesto lateral do sistema | Android 10 (API 29) | A reserva de borda só é aplicada quando os gestos de borda do Atlas estão ativados nas Configurações. |

## Compilação

O projeto é compilado automaticamente no **GitHub Actions** a cada envio na ramificação principal (`main`), gerando o APK assinado.

### Pelo Android Studio ou Gradle

Abra a pasta raiz do projeto no Android Studio e execute `./gradlew assembleRelease` (ou `./gradlew assembleDebug`).

## Contribuições

Sugestões e melhorias de código são bem-vindas por meio de envio de código para revisão. Consulte a licença antes de redistribuir alterações.

## Licença

Distribuído sob a licença **MIT**. Veja [LICENSE](LICENSE).
