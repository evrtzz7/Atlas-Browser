# Política de Segurança — Atlas Browser

## Versões suportadas

| Versão | Suporte a correções de segurança |
| :--- | :--- |
| `0.0.6` (branch `main` / release mais recente) | Sim |
| Builds antigos não publicados | Não |

## Como relatar uma vulnerabilidade

Não abra uma Issue pública para falhas de segurança no WebView, vazamento de dados de navegação, downloads ou problemas de assinatura do APK.

Reporte em privado pelo **GitHub Security Advisories** do repositório:
https://github.com/evrtzz7/Atlas-Browser/security/advisories/new

Inclua, se possível:
- Descrição clara do problema e impacto.
- Passos para reproduzir.
- Versão do APK (`versionName` / `versionCode`) e versão do Android.
- Prova de conceito mínima, sem incluir dados pessoais ou senhas.

## Escopo de segurança do projeto

- Isolamento do modo anônimo, permissões por site, AdBlock e bloqueio de intents externos (`IntentFirewall`).
- Segurança do gerenciador de downloads, leitor de QR Code e visualizador de PDF.
- Integridade do pipeline de build e assinatura (nenhuma keystore, senha ou token deve ser commitado no repositório).
