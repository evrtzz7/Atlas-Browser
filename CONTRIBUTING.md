# Guia de Contribuição — Atlas Browser

Obrigado pelo interesse em contribuir com o Atlas Browser.

## Como contribuir

1. Faça um fork do repositório `evrtzz7/Atlas-Browser`.
2. Crie uma branch descritiva a partir de `main` (ex.: `fix/reordenacao-atalhos` ou `feat/novo-gesto`).
3. Faça alterações pequenas, diretas e testáveis.
4. Abra um Pull Request explicando o que mudou, por que mudou e como você testou no aparelho.

## Padrões do projeto

- **Linguagem e UI:** Kotlin com Views/XML seguindo a identidade visual atual do Atlas Browser (rápido, enxuto e pensado para uso com uma mão).
- **Versionamento:** o `versionCode` no GitHub Actions sobe automaticamente (`GITHUB_RUN_NUMBER + 23`). Atualize `versionName` em `app/build.gradle` e no log de `.github/workflows/build.yml` juntos quando lançar uma nova versão.
- **Build e assinatura:** nunca commite arquivos `.jks`, `.keystore`, senhas ou tokens. O workflow `.github/workflows/build.yml` exige os 4 secrets fixos (`ATLAS_KEYSTORE_BASE64`, `ATLAS_STORE_PASSWORD`, `ATLAS_KEY_ALIAS`, `ATLAS_KEY_PASSWORD`) e não deve voltar para assinatura `debug`.
- **Qualidade:** evite deixar arquivos soltos no repositório e mantenha XMLs e código Kotlin limpos.

## Licença das contribuições

Este repositório disponibiliza os arquivos `LICENSE` (GNU GPL v3.0 — tradução informativa em português) e `LICENSE-MIT` (MIT em português). Ao enviar um Pull Request, você concorda que sua contribuição pode ser distribuída sob os mesmos termos de licenciamento do projeto.

## Relato de bugs

Ao abrir uma Issue de bug, informe:
- Versão do Atlas Browser (`versionName` e `versionCode`).
- Modelo do aparelho e versão do Android.
- Passos para reproduzir e captura de tela, se houver.
