# Nexus Offline AI

Aplicativo Android nativo para preparar a execução local de modelos GGUF com llama.cpp.

## Interface implementada

- Início com atalhos para programação, explicação de código, escrita e ideias.
- Histórico local com busca, renomear e excluir conversas.
- Biblioteca de arquivos GGUF com seleção e remoção do registro local.
- Tela de conversa com seletor de modelo, anexo, ditado do Android, copiar e compartilhar.
- Ajustes com tema escuro/claro e diagnóstico da biblioteca JNI.
- Navegação inferior com animações leves.

## Estado real da execução

A interface e o armazenamento local foram implementados. O aplicativo ainda **não carrega GGUF nem gera respostas de IA**. As mensagens de conversa são salvas localmente e a interface informa explicitamente que o motor de inferência ainda não está conectado. Os anexos são registrados como URIs do seletor de documentos, mas seu conteúdo ainda não é interpretado pelo motor.

## Tecnologias

- Java 17 e C++17
- Android Gradle Plugin 8.7.3
- Android SDK 35
- NDK e CMake 3.22.1
- llama.cpp (atualmente obtido pelo CMake a partir de `master`)
- ABI inicial: `arm64-v8a`

## Build

O workflow GitHub Actions em `.github/workflows/android-apk.yml` compila o APK de depuração ARM64 e publica o resultado como artefato do workflow. A primeira compilação baixa o llama.cpp e precisa de conexão com a internet.

## Próximas etapas técnicas

1. Fixar uma revisão específica do llama.cpp e confirmar compatibilidade das APIs.
2. Implementar carregamento/descarregamento do modelo GGUF pela JNI.
3. Conectar a geração incremental, cancelamento e liberação de memória.
4. Ler e processar os anexos selecionados.
5. Validar uso de RAM, estabilidade e desempenho em dispositivos ARM64 de entrada.

Nenhuma compilação real ou execução de modelo é declarada apenas pela existência do workflow ou da interface.
