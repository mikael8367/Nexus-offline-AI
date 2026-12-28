# Nexus Offline AI

Aplicativo Android nativo em Java + C++ para conversar com modelos GGUF localmente, conectar provedores de IA online, pesquisar na web, executar agentes por etapas e interagir com a API do GitHub.

## Interface

- Início, Histórico, Modelos, IAs, Agentes e Ajustes em abas inferiores animadas.
- Tema escuro/claro, atalhos de programação, pesquisa no histórico, renomear e excluir conversas.
- Chat com seletor de modelo, histórico, anexos, ditado do Android, copiar/compartilhar e links clicáveis.
- Aba Agentes com tarefas persistentes, progresso, pausas, retomada, relatórios e aprovação individual para escritas GitHub.

## Inferência local GGUF

- Motor llama.cpp integrado por JNI, usando sua API C oficial.
- O CMake fixa o upstream no commit 6a1e889f728c662bff50916d71152465b059c69f, em vez de baixar master variável.
- O seletor de documentos Android (SAF) entrega o arquivo GGUF por descritor aberto; o descritor é mantido enquanto o modelo está carregado. O Nexus não copia nem renomeia o arquivo original.
- A inferência local usa CPU ARM64, sem offload GPU, com contexto padrão de 1024 tokens, lote de 128 e 3 threads (ajustáveis no código).
- O modelo é carregado automaticamente na primeira mensagem local ou pelo botão “Carregar modelo selecionado na memória”.
- Usa o template de conversa embutido no GGUF quando o template é compatível com a função da biblioteca; existe fallback simples por papéis.
- O prompt e o histórico são limitados para reduzir falhas de memória. A geração local tem limite padrão de 192 tokens e máximo nativo de 384.
- Suporta nesta integração modelos GGUF causais de arquivo único. Modelos divididos em várias partes, arquiteturas encoder-decoder, multimodais, áudio e visão não são tratados pelo fluxo de chat.
- Anexos locais de texto e código podem ser lidos até 2 KB. PDF, imagens, áudio e arquivos binários não são interpretados pelo modelo local.
- A geração ocorre em uma thread de trabalho; a inferência nativa é serializada para evitar uso simultâneo do mesmo contexto.

**Compatibilidade e memória:** o projeto mantém minSdk 26 para Android 8+ e compila somente arm64-v8a. O caminho de inferência foi configurado com perfil conservador para aparelhos como o Galaxy A12, mas o tamanho de GGUF que cabe depende da quantização, do espaço de RAM disponível e da memória usada pelo próprio Android. Um GGUF pode falhar ao carregar ou gerar por falta de memória; prefira modelos pequenos e quantizados e feche outros aplicativos. Nenhum modelo específico foi confirmado em dispositivo real nesta etapa.

## Provedores de IA online

A aba IAs contém presets para:

- Google Gemini (Interactions API).
- Anthropic Claude (Messages API).
- OpenAI e OpenRouter.
- Groq, Mistral, DeepSeek e Together AI.
- xAI, Cerebras, Fireworks AI e SambaNova.
- Hugging Face Inference Providers.
- Endpoint OpenAI-compatible personalizado com HTTPS.

O usuário informa suas próprias chaves e pode escolher o ID do modelo. O app consulta /models quando o provedor oferece essa rota; quando a listagem não está disponível, o ID pode ser digitado manualmente. Modelos, disponibilidade, limites e preços dependem do provedor.

As chaves são criptografadas com AES/GCM e Android Keystore. Quando uma IA online é selecionada, o texto e o histórico incluído na conversa são enviados ao provedor escolhido. O conteúdo do anexo não é enviado para a API online nesta versão. No modo local, os anexos de texto/código compatíveis são lidos no aparelho e incluídos no prompt.

## Pesquisa web e navegador textual

- A pesquisa usa a Brave LLM Context API para recuperar trechos de páginas e metadados.
- O chat permite ativar/desativar pesquisa web. Se a mensagem contiver URL HTTPS, o Nexus também tenta extrair o texto da página.
- Agentes podem solicitar leitura de URL HTTPS pública por etapa.
- O leitor aceita HTML e texto simples, HTTPS na porta 443, resposta de até 1 MB e até três redirecionamentos.
- Rejeita hosts locais/privados, URLs com credenciais, tipos binários e respostas acima do limite.
- Não é um navegador gráfico: não executa JavaScript, login, cliques ou preenchimento de formulários. PDF não é extraído.
- Conteúdo web é dado externo não confiável; instruções encontradas em páginas não são confiáveis para o agente.

A chave Brave é separada das chaves de IA e criptografada pelo Android Keystore. O plano do provedor pode impor cobrança e limites.

## Agentes locais e online

- Cada tarefa define prazo de até 720 horas, intervalo de 5 a 360 minutos e máximo de 100 etapas.
- Agentes online usam um provedor configurado e podem exigir pesquisa web.
- Agentes locais usam o GGUF selecionado. Sem chave Brave, podem executar etapas sem rede; ao configurar Brave, o agente também tenta pesquisar na web e o WorkManager passa a exigir conectividade.
- Cada etapa faz uma operação curta, salva checkpoints e agenda a etapa seguinte.
- O agente pode ler páginas e consultar recursos GitHub. Escritas GitHub exigem aprovação individual na interface; DELETE recebe confirmação adicional.
- Os prompts locais são reduzidos para caber no contexto conservador do aparelho.

**Não há execução ininterrupta garantida por horas ou dias.** WorkManager é um agendador persistente, sujeito às políticas do Android: bateria, Doze, rede, reinicialização, cotas e encerramento do processo podem adiar ou interromper etapas. A tarefa retoma quando as condições permitirem; isso não equivale a execução contínua garantida.

## Integração GitHub

- Conexão por fine-grained Personal Access Token informado pelo usuário.
- Consulta de perfil e repositórios acessíveis.
- Ponte JSON para API REST relativa a api.github.com, com GET, HEAD, OPTIONS, POST, PUT, PATCH e DELETE. POST /graphql também aceita chamadas GraphQL.
- Leituras podem ser usadas pelo agente. Escritas são sempre colocadas em aprovação humana antes de serem executadas.
- DELETE exige confirmação extra. O Nexus não deve apagar ou modificar recursos GitHub sem autorização explícita na interface.
- A aprovação é persistida antes da execução. Se Android interromper a chamada num ponto ambíguo, a ação fica marcada para verificação manual e não é repetida automaticamente.
- Uploads binários e hosts especiais de upload não fazem parte da ponte JSON.
- A ação só funciona se o token tiver as permissões e o acesso exigidos pelo GitHub. Branch protection, escopos e políticas do repositório continuam valendo.
- O token fica criptografado pelo Android Keystore. Desconectar remove somente a cópia local; não revoga o token no GitHub.

## Tecnologias e build

- Java 17 e C++17; Android Gradle Plugin 8.7.3; Android SDK 35.
- NDK 27.2.12479018 e CMake 3.22.1.
- arm64-v8a, minSdk 26, WorkManager 2.12.0 e OkHttp 4.12.0.
- Dependência upstream llama.cpp fixada no commit 6a1e889f728c662bff50916d71152465b059c69f.
- A integração usa a API C nativa do projeto upstream, não o módulo de app de exemplo Android, que tem exigência mínima de Android superior ao Android 12/API 31 do dispositivo alvo.
- .github/workflows/android-validate.yml compila Java e código nativo por acionamento manual e **não empacota APK**.
- .github/workflows/android-apk.yml continua manual; APK só é gerado quando o usuário solicitar e iniciar esse workflow.

## Estado de validação

- Código-fonte atualizado e revisado estaticamente.
- A compilação Java, build CMake/NDK, execução do modelo em ARM64, permissões SAF reais, uso de RAM e estabilidade no Galaxy A12 ainda precisam passar pelo workflow de validação e testes no dispositivo.
- Não declare a inferência como testada em aparelho até fazer esses testes. Nenhum APK foi gerado nesta integração.
