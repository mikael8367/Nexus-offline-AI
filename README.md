# Nexus Offline AI

Aplicativo Android nativo para executar modelos GGUF localmente usando llama.cpp.

## Estado

Fundação inicial do projeto. Esta etapa ainda não contém interface gráfica, carregamento de modelos, geração de texto ou APK publicado.

## Tecnologias

- Java 17
- C++17
- Android Gradle Plugin 8.7.3
- Android NDK / CMake 3.22.1
- llama.cpp (obtido durante a configuração CMake)
- ABI inicial: arm64-v8a

## Estrutura

- `app/src/main/java`: ponto de entrada Android.
- `app/src/main/cpp`: camada nativa JNI e configuração do llama.cpp.
- `app/build.gradle`: configuração do módulo Android.

## Compilação

Abra o projeto em um ambiente Android com JDK 17, Android SDK 35, NDK e CMake 3.22.1 instalados. O CMake baixa o código do llama.cpp durante a configuração, portanto a primeira compilação exige conexão com a internet.

## Próximas etapas

1. Fixar o llama.cpp em uma revisão específica após validar a compilação.
2. Implementar ciclo de vida do modelo GGUF (abrir, descarregar e liberar recursos).
3. Implementar tokenização e geração incremental.
4. Adicionar seleção de arquivo GGUF usando o Storage Access Framework.
5. Criar interface somente em uma etapa posterior.

## Limitações atuais

O método JNI atual apenas inicializa o backend. Ele não carrega nem executa modelos GGUF. Nenhum APK foi gerado ou testado nesta etapa.
