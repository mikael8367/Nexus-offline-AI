# Nexus Offline AI

Aplicativo Android nativo (Java + C++) para organizar modelos GGUF e conversar com provedores de IA via API.

## Recursos implementados na interface

- Início com atalhos de programação, explicação de código, escrita e ideias.
- Histórico local com busca, renomear e excluir conversas.
- Biblioteca GGUF: escolher arquivo pelo seletor Android, definir um nome próprio, selecionar, renomear e remover o registro.
- A biblioteca guarda a URI persistente do documento; o arquivo original permanece no local escolhido pelo usuário e não é copiado para a memória privada do app.
- Aba IAs com OpenRouter, Groq, Mistral e endpoint OpenAI-compatible personalizado.
- Configuração de endpoint HTTPS, ID do modelo e chave de API.
- Envio de texto e histórico para provedores OpenAI-compatible configurados; respostas aparecem no chat.
- Chaves de API e token GitHub criptografados com AES/GCM usando chave mantida pelo Android Keystore.
- Integração GitHub em modo somente leitura: valida a conta e lista até 20 repositórios recentes.
- Ajustes com tema escuro/claro, diagnóstico JNI e navegação inferior animada.

## Limitações atuais

- O carregador local GGUF e a geração de texto com llama.cpp ainda não estão ligados à interface. Selecionar um GGUF registra o documento, mas não o executa.
- Os provedores online aceitam mensagens de texto. Envio de anexos para esses provedores ainda não está implementado.
- O endpoint personalizado precisa ser HTTPS e compatível com o formato OpenAI Chat Completions (/chat/completions).
- O endpoint OpenAI-compatible da Mistral está documentado pelo provedor como preview; compatibilidade e recursos podem variar conforme modelo.
- A conexão GitHub lista conta e repositórios; não cria, altera, envia nem exclui arquivos ou branches.
- Serviços online podem ter custos, limites e regras próprias. O usuário fornece e administra suas próprias chaves.

## Tecnologias

- Java 17 e C++17
- Android Gradle Plugin 8.7.3
- Android SDK 35
- NDK e CMake 3.22.1
- llama.cpp (atualmente baixado pelo CMake a partir de master; versão ainda não fixada)
- ABI inicial: arm64-v8a
- Android Keystore + AES/GCM para segredos

## Build

O workflow .github/workflows/android-apk.yml é manual (workflow_dispatch). Ele compila o APK de depuração ARM64 e publica o artefato quando for iniciado manualmente na aba Actions.

## Próximas etapas técnicas

1. Fixar uma revisão específica do llama.cpp e validar as APIs nativas.
2. Implementar carregamento/descarregamento GGUF pela JNI.
3. Ligar geração incremental, cancelamento e liberação de memória.
4. Fazer upload de anexos de forma explícita e consentida para provedores que suportem arquivos.
5. Testar chamadas reais de API, GitHub em diferentes permissões, uso de RAM e estabilidade em dispositivos ARM64 de entrada.

Não declare build real ou execução de modelo sem executar os testes correspondentes.
