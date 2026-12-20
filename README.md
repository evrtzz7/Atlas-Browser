# Atlas

Navegador para Android, escrito do zero em Kotlin com o WebView padrão do sistema.

## Recursos

- Abas normais e abas privadas
- Barra de endereço: digite um endereço ou faça uma busca (DuckDuckGo, Google ou Bing)
- Favoritos e histórico
- Bloqueio de anúncios e rastreadores (lista de domínios, pode ser desligado)
- Modo desktop e JavaScript ligável/desligável
- Downloads pelo gerenciador de downloads do Android
- Upload de arquivos e vídeo em tela cheia
- Compartilhar a página e abrir no navegador externo
- Apagar dados de navegação nas configurações

## Limitações conhecidas

- As abas não são restauradas se o Android encerrar o app.
- Abas privadas não gravam histórico. Ao fechar a última aba privada, o app apaga
  cookies e o armazenamento dos sites, inclusive os das abas normais.
- A lista de bloqueio é curta. Ela não substitui um bloqueador completo.
- Downloads: no Android 10 ou superior vão para a pasta Downloads. Em versões anteriores
  ficam na pasta do próprio app.

## Gerar o APK pelo GitHub

1. Vá em **Actions**, escolha **Build APK** e clique em **Run workflow** (ou faça um push).
2. Ao terminar, baixe o artifact **Atlas-apk**. Dentro dele está `app-debug.apk`.

Requisitos do projeto: Android 8.0 (API 26) ou superior, JDK 17, Gradle 8.7, AGP 8.5.2, Kotlin 1.9.24.
