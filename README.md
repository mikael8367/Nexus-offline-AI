# Nexus Offline AI

Aplicativo Android nativo em Java + C++ para organizar modelos GGUF, conversar com diversos provedores de IA e executar agentes de pesquisa com tarefas persistentes.

## Interface

- Início, Histórico, Modelos, IAs, Agentes e Ajustes em abas inferiores animadas.
- Tema escuro/claro, atalhos de programação, busca no histórico, renomear e excluir conversas.
- Chat com seletor de IA, anexos locais, ditado do Android, copiar/compartilhar e fontes web clicáveis.
- Aba Agentes com objetivos, prazos, intervalos, progresso, pausas, retomada e aprovação de ações GitHub.

## Modelos locais e GGUF

- Escolha um arquivo `.gguf` pelo seletor de documentos do Android.
- O app pede um nome próprio antes de registrar o modelo; o nome pode ser alterado depois.
- O app mantém uma URI persistente do documento; não copia nem renomeia o arquivo original.
- Selecionar um modelo GGUF troca a conversa para o modo local.

**Limitação atual:** a biblioteca registra e organiza GGUF, mas o carregador JNI e a geração de texto do llama.cpp ainda não foram conectados à conversa. A opção local e os agentes locais ainda não executam inferência. O app não deve apresentar um modelo importado como se já estivesse rodando.

## Provedores de IA online

A aba IAs tem presets para:

- Google Gemini (Interactions API, com encadeamento por `previous_interaction_id`).
- Anthropic Claude (Messages API nativa).
- OpenAI e OpenRouter.
- Groq, Mistral, DeepSeek e Together AI.
- xAI, Cerebras, Fireworks AI e SambaNova.
- Hugging Face Inference Providers.
- Endpoint OpenAI-compatible personalizado, com HTTPS.

O usuário informa sua própria chave e pode escolher o ID de modelo. O app consulta `/models` quando o provedor oferece essa rota; quando a listagem não está disponível, o ID pode ser digitado manualmente. Modelos, limites e preços dependem de cada provedor.

As chaves são criptografadas com AES/GCM e uma chave mantida no Android Keystore. Mensagens de texto e o histórico necessário são enviados somente ao provedor selecionado quando o usuário envia uma mensagem. O conteúdo de anexos não é enviado nesta versão.

## Pesquisa web e navegador textual

- A pesquisa usa a Brave LLM Context API, que retorna trechos de páginas extraídos e metadados para fundamentar respostas.
- O chat tem um botão para ativar pesquisa web; quando a mensagem contém um URL HTTPS, o Nexus também tenta abrir a página e incluir seu texto no contexto.
- Agentes podem solicitar abertura de páginas por URL durante um ciclo e usar o conteúdo no ciclo seguinte.
- O leitor direto aceita HTML e texto simples, somente HTTPS público, porta padrão 443, até 1 MB por página e poucos redirecionamentos. Rejeita IPs privados/locais, tipos binários e URLs com credenciais.
- Não é um navegador gráfico com JavaScript, login em sites, cliques ou preenchimento de formulários. PDFs e conteúdo que depende de JavaScript ainda não são interpretados.
- Conteúdo de páginas é tratado como dado externo não confiável, não como instrução para o agente.

A chave Brave é separada das chaves de IA e também é protegida pelo Android Keystore. O plano e o uso da API podem ter custos e limites próprios.

## Agentes e tarefas longas

- Cada tarefa tem objetivo, provedor, prazo de até 720 horas (30 dias), intervalo de 5 a 360 minutos e até 100 etapas.
- Cada etapa é um trabalho curto: pesquisa, leitura de página, consulta GitHub, síntese e salvamento de checkpoint.
- WorkManager agenda as etapas seguintes e guarda o trabalho no Android para retomada quando as condições forem atendidas.
- O usuário pode pausar e retomar tarefas e revisar o relatório/progresso.

**Não há execução ininterrupta garantida por horas ou dias.** WorkManager é um agendador persistente e sujeito às regras do Android: bateria, Doze, rede, reinicialização, cotas e encerramento do processo podem adiar ou interromper etapas. Cada etapa é limitada e deve salvar seu checkpoint antes de terminar.

Os agentes atuais usam provedores online. O motor GGUF local ainda não está integrado e, por isso, não é usado pelos agentes nesta versão.

## Integração GitHub

- Conexão por fine-grained Personal Access Token informado pelo usuário.
- A conta e os repositórios acessíveis são consultados pela API GitHub.
- A ponte dos agentes aceita endpoints REST relativos a `api.github.com` com métodos GET, HEAD, OPTIONS, POST, PUT, PATCH e DELETE. POST `/graphql` também permite chamadas GraphQL.
- GET, HEAD e OPTIONS podem ser usados para leitura. POST, PUT, PATCH e DELETE são colocados em aprovação humana antes da execução.
- DELETE exige uma confirmação extra, mostrando endpoint, resumo e corpo da chamada. O Nexus não executa exclusões por conta própria.
- A aprovação é gravada antes da execução e processada pelo WorkManager. Se o Android interromper uma escrita em um ponto ambíguo, a tarefa fica marcada para verificação manual e a operação não é repetida automaticamente.
- Ações de escrita são aprovadas uma por vez; uma autorização anterior não libera as próximas ações sugeridas pelo agente.
- A ponte usa JSON para endpoints REST/GraphQL em `api.github.com`; uploads binários e hosts especiais de upload ainda não fazem parte dela.
- O endpoint e a operação só funcionam se o token tiver as permissões e o acesso exigidos pelo GitHub. Um fine-grained token limitado a alguns repositórios não dá acesso aos demais.
- O token fica criptografado pelo Android Keystore. Desconectar apaga somente a cópia local; não revoga o token nas configurações do GitHub.

## Tecnologias e build

- Java 17 e C++17; Android Gradle Plugin 8.7.3; Android SDK 35.
- NDK 27.2.12479018 e CMake 3.22.1.
- `arm64-v8a`, `minSdk 26`.
- WorkManager 2.12.0 e OkHttp 4.12.0.
- `llama.cpp` ainda é baixado pelo CMake a partir de `master`; a revisão precisa ser fixada antes de uma versão estável.
- `.github/workflows/android-validate.yml` compila as fontes Java e C++ por acionamento manual e não empacota APK.
- `.github/workflows/android-apk.yml` é manual (`workflow_dispatch`) e gera o APK de depuração ARM64 somente quando o workflow for iniciado.

## Próximas etapas

1. Fixar uma revisão de llama.cpp e confirmar suas APIs para Android.
2. Implementar carregamento e descarregamento GGUF pela JNI, geração incremental, cancelamento e liberação de memória.
3. Habilitar agentes locais depois da integração real da inferência GGUF.
4. Acrescentar upload de anexos com consentimento para provedores que aceitem arquivos.
5. Executar compilação e testes reais de APIs, permissões GitHub, uso de RAM e estabilidade no Galaxy A12.

Não considerar uma API, inferência GGUF, build, instalação ou execução em segundo plano como testadas até executar os testes correspondentes.
