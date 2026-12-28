# Nexus Offline AI

Aplicativo Android nativo em Java + C++ para organizar arquivos GGUF e conversar com vários provedores de IA.

## Interface

- Início, Histórico, Modelos, IAs e Ajustes em abas inferiores animadas.
- Tema escuro/claro, atalhos de programação, busca no histórico, renomear e excluir conversas.
- Tela de chat com seletor de IA, anexos locais, ditado do Android, copiar e compartilhar.

## Biblioteca de modelos GGUF

- Escolha um arquivo `.gguf` pelo seletor de documentos do Android.
- O app solicita um nome próprio antes de registrar o modelo na biblioteca.
- O nome pode ser alterado depois; selecionar um GGUF muda o chat para o modo local.
- O app mantém uma URI persistente do documento; não copia o arquivo para a memória privada nem altera o arquivo original.
- A permissão de leitura persistente é verificada; se o provedor de arquivos não oferecer essa permissão, o app não registra uma referência que pode expirar.

**Limitação:** a biblioteca registra e organiza os GGUF, mas o carregador JNI e a geração real do llama.cpp ainda não estão integrados à tela. Escolher um arquivo não significa que ele já esteja sendo executado.

## Provedores de IA online

A aba IAs inclui configurações para:

- Google Gemini (Interactions API, com continuidade de conversa por `previous_interaction_id`).
- Anthropic Claude (Messages API nativa).
- OpenAI (Chat Completions).
- OpenRouter, Groq e Mistral.
- DeepSeek e Together AI.
- Endpoint OpenAI-compatible personalizado, com HTTPS.

Em cada conexão, o usuário informa o nome, o endpoint quando aplicável, o ID exato do modelo e a própria chave de API. Os presets fornecem endpoints; IDs de modelos podem variar, então a configuração pode ser editada.

Mensagens de texto e o histórico relevante são enviados ao provedor online selecionado. Anexos não são transmitidos nesta versão. Serviços online podem cobrar pelo uso e seguem suas próprias políticas e limites.

As chaves de API são criptografadas com AES/GCM e uma chave guardada pelo Android Keystore. O texto das conversas não é enviado automaticamente: somente quando o usuário seleciona um provedor online e envia uma mensagem.

## Integração GitHub

- Conexão manual por fine-grained Personal Access Token.
- Orientação de permissão mínima: Metadata Read-only para consultar conta e repositórios acessíveis.
- Consulta da conta e de até 20 repositórios recentes; até 8 aparecem na tela.
- A integração é somente leitura: não cria, edita, envia nem exclui arquivos, branches ou repositórios.
- O token é protegido pelo Android Keystore. Desconectar remove a cópia local, mas não revoga o token na conta GitHub.

## Tecnologias e build

- Java 17, C++17, Android Gradle Plugin 8.7.3, Android SDK 35.
- NDK 27.2.12479018, CMake 3.22.1.
- ABI inicial `arm64-v8a`; `minSdk 26`.
- `llama.cpp` é obtido atualmente pelo CMake a partir de `master`; a revisão ainda precisa ser fixada.
- O workflow `.github/workflows/android-apk.yml` é manual (`workflow_dispatch`) e publica o APK de depuração ARM64 como artefato quando iniciado pelo usuário.

## Próximas etapas

1. Fixar uma revisão de llama.cpp e validar a compatibilidade das APIs.
2. Implementar carregamento e descarregamento de GGUF pela JNI.
3. Implementar geração incremental, cancelamento e liberação de memória.
4. Acrescentar suporte explícito a anexos nos provedores que aceitam arquivos.
5. Testar chamadas reais dos provedores e do GitHub, uso de RAM e estabilidade no Galaxy A12 e em outros dispositivos ARM64.

Não considerar build, instalação, teste real de APIs ou execução de GGUF como concluídos sem executar esses testes.
