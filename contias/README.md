# Contias

## Arranque rápido

Execute os passos por ordem a partir de `contias/`. Instale o Docker com Compose e o JDK 25. Para iniciar também o frontend, instale o Node.js 24 com npm. O Maven Wrapper descarrega o Maven 3.9.11 na primeira execução.

1. **Recriar a base de dados local e iniciar o PostgreSQL e o Tesseract em conjunto.** O primeiro comando elimina os dados locais.

   ```sh
   docker compose -f compose.local.yaml down --volumes
   docker compose -f compose.local.yaml up -d --build db tesseract
   ```

2. **Iniciar o backend Java.**

   ```sh
   cd backend
   ./mvnw spring-boot:run
   ```

3. **Iniciar o frontend.** Num segundo terminal, a partir de `contias/`, execute os comandos abaixo.

   ```sh
   cd frontend
   npm ci
   npm start
   ```

Abra [Contias local](http://127.0.0.1:4292).

Aplicação autónoma para gerir faturas de compra em euros. Cada instalação usa a sua própria base de dados. Não é necessário configurar a empresa.

**Uso local.** A aplicação não pede autenticação. Qualquer pessoa com acesso pode consultar, alterar e eliminar faturas de forma permanente. Os endereços publicados usam a interface de loopback. Não exponha a aplicação à Internet. Os volumes persistentes não substituem cópias de segurança.

## Ambiente local

A partir de `contias/`, inicie o PostgreSQL 17 e o Tesseract (OCR).

```sh
docker compose -f compose.local.yaml up -d --build db tesseract
```

Em dois terminais separados, ambos a partir de `contias/`, execute os comandos seguintes.

**Backend**

```sh
cd backend
./mvnw spring-boot:run
```

No Windows, execute `.\mvnw.cmd spring-boot:run` no PowerShell a partir de `backend/`. Para os testes, execute `.\mvnw.cmd test`.

**Frontend**

```sh
cd frontend
npm ci
npm start
```

Abra [Contias local](http://127.0.0.1:4292). O Angular encaminha os pedidos de `/api` para a porta 8092. O perfil predefinido é `local`. O PostgreSQL usa a porta 15442, a base de dados `contias` e o utilizador `contias`. O Flyway aplica as migrações e carrega as categorias no arranque.

Para parar, use Ctrl+C nos dois terminais e execute `docker compose -f compose.local.yaml down` na pasta `contias/`.

Para recriar a base de dados do zero, execute `docker compose -f compose.local.yaml down --volumes` antes de voltar a iniciar os serviços. **Esta operação elimina os dados locais.**

## Ambiente dev

A partir de `contias/`, execute `docker compose up -d --build`. Abra [Contias dev](http://127.0.0.1:8093) após o arranque. O Spring Boot serve a aplicação Angular e a API. A base de dados fica na rede interna do Docker e usa um volume diferente do ambiente local.

Use `docker compose logs app` para consultar o arranque e `docker compose down` para parar. Evite a opção `-v`, que elimina os volumes de dados. O perfil `prod` está vazio.

Os ficheiros Compose incluem palavras-passe de desenvolvimento. Para as substituir antes do primeiro arranque, exporte `DB_PASSWORD` nos terminais do Compose e do backend local. Alterar a variável não muda a palavra-passe de uma base de dados já inicializada.

## Extração de texto

O PDFBox lê o texto dos PDF no processo Java. Para imagens e páginas digitalizadas, o Tesseract reconhece texto em português e inglês. Ambos os modos usam a mesma etapa de construção do Docker e processam os documentos localmente.

- No perfil `local` (`OCR_EXECUTION_MODE=docker`), o backend chama `docker compose exec -T` no serviço `tesseract`. O terminal ou IDE precisa de acesso ao Docker. Se iniciar o backend fora de `ai_labs/`, `contias/` ou `contias/backend/`, defina `OCR_COMPOSE_FILE` com o caminho absoluto para `compose.local.yaml`.
- Nos restantes perfis (`OCR_EXECUTION_MODE=native`), o backend executa o Tesseract incluído na própria imagem da aplicação. Não precisa de acesso ao Docker nem de outro serviço.

Em **Carregar fatura**, a aplicação guarda o ficheiro e a fatura na mesma transação e confirma a receção. Pode sair do ecrã ou carregar mais ficheiros. O filtro **Pendentes** mostra as faturas **Em espera**, **Em processamento** e **Por rever**. Enquanto estiverem em espera ou em processamento, não pode abrir, alterar, descarregar ou eliminar as faturas.

A fila fica no PostgreSQL. O backend processa uma fatura de cada vez por ordem de chegada. Após uma interrupção, retoma a fatura em curso antes de passar à seguinte. A lista atualiza-se a cada três segundos enquanto houver faturas visíveis em espera ou em processamento.

Se a extração de texto, o preenchimento por IA ou outra etapa falhar, a fatura fica **Por rever**, com um aviso em **Todas** e **Pendentes**. Pode abrir a fatura e preenchê-la manualmente. Pode guardar alterações e voltar a tentar o processamento enquanto a fatura estiver **Por rever** e tiver o aviso.

Escolha **Tentar novamente** nos detalhes da fatura para voltar a colocar a fatura na fila. Se já houver texto, a aplicação reutiliza-o. Caso contrário, repete a extração antes de chamar a IA. A nova tentativa só preenche campos vazios. Se tiver êxito, o aviso desaparece e a fatura continua **Por rever** em **Todas** e **Pendentes**.

No registo manual e na edição, selecionar um ficheiro inicia a extração de texto no formulário. Pode editar os outros campos durante a extração. Só ao guardar é que a aplicação regista essas alterações.

Use **Extrair texto** para repetir a operação, inclusive ao editar uma fatura com ficheiro. Se já existir texto, confirme a substituição ou cancele para manter o conteúdo atual. Reveja o resultado, sobretudo em páginas com texto e imagens. O reconhecimento pode falhar ou interpretar mal os valores.

Cada extração de texto tem um limite de 90 segundos. Na extração manual, se não houver texto ou a operação falhar, o formulário avisa e mantém o texto existente. Pode guardar sem texto e voltar a tentar mais tarde.

## Preenchimento automático

Para usar o preenchimento automático, inicie o Ollama e execute `ollama pull qwen3.5:9b` no servidor do modelo. O Spring AI liga-se ao Ollama em `http://localhost:11434` no perfil local e em `http://host.docker.internal:11434` no Compose de desenvolvimento. Para usar outro endereço acessível ao backend, defina `SPRING_AI_OLLAMA_BASE_URL`.

No perfil `local`, os logs detalhados da IA estão ativos por omissão. Para os desativar, defina `CONTIAS_AI_DEBUG_LOGS=false` no ambiente do backend. No Compose de desenvolvimento, os logs detalhados ficam desativados por omissão e podem ser ativados com `CONTIAS_AI_DEBUG_LOGS=true`.

Todos os pedidos da Contias ao Ollama usam, por omissão, uma janela de contexto de 4096 tokens e o modo de raciocínio desativado. Em `backend/src/main/resources/application.properties`, altere `spring.ai.ollama.chat.num-ctx` para definir o número de tokens e `spring.ai.ollama.chat.think` para ativar (`true`) ou desativar (`false`) o raciocínio. Reinicie o backend para aplicar as alterações.

Após cada resposta, procure `AI_MODEL_OUTPUT` nos logs do backend para ver a resposta original e, quando o Ollama o devolver, o campo `thinking`. A entrada `AI_VALIDATION` mostra os campos aceites e rejeitados e os códigos SNC aceites. Ambas usam o identificador da fatura ou do pedido. A resposta pode conter dados da fatura.

Em **Carregar fatura**, a aplicação envia ao Ollama o texto extraído e o nome do ficheiro em separado, num único pedido. Quando há texto, o pedido inclui os seis campos da fatura e as categorias selecionáveis do SNC. O modelo não consulta faturas anteriores nem fontes externas.

- O texto da fatura tem prioridade. Para confirmar ou completar a data de emissão, o modelo procura no nome do ficheiro uma data válida no formato `AAAAMMDD` e, se não a encontrar, no formato `DDMMAAAA`. As palavras em português podem complementar a descrição se forem compatíveis com o texto.
- As instruções limitam o uso do nome do ficheiro à data e à descrição. As categorias exigem um excerto do texto da fatura.
- Se a extração terminar sem encontrar texto, a aplicação pede apenas a data e a descrição a partir do nome do ficheiro. Por exemplo, `20261215_EDP_Eletricidade.pdf` pode sugerir 15/12/2026 e «Eletricidade». Se a análise tiver êxito, a fatura fica **Por rever**, sem aviso nem botão **Tentar novamente**.
- Se a extração falhar ou exceder o tempo limite, a aplicação não chama a IA. A fatura fica **Por rever** com um aviso de extração e pode voltar a tentar. Se for a análise do nome do ficheiro a falhar, o aviso indica uma falha da IA.
- Se o campo de categorias estiver vazio, a aplicação seleciona todas as categorias claramente identificadas. Quando a classificação for ambígua, pode consultar o excerto da fatura e adicionar uma sugestão. As sugestões por aceitar não contam como seleção. As sugestões guardadas mantêm-se durante a revisão até aceitar a fatura ou alterar o ficheiro ou o texto extraído.
- Ao clicar em **Extrair texto** e aceitar o texto extraído, a aplicação volta a pedir apenas as categorias. Mantém as seleções existentes e apresenta novas opções para revisão. A extração automática ao substituir o ficheiro não chama o modelo.
- Ao processar uma fatura na fila, incluindo em **Tentar novamente**, o backend aguarda até 15 minutos no perfil `local` e até cinco minutos nos perfis `dev` e `prod`. Para alterar o limite, defina `CONTIAS_AI_INVOICE_TIMEOUT` no ambiente do backend ou do Compose de desenvolvimento e reinicie a aplicação. Use uma duração positiva, por exemplo `20m`.
- O pedido de sugestões de categorias no formulário tem um limite de cinco minutos. A aplicação não repete automaticamente pedidos falhados. Se a IA falhar, pode preencher a fatura manualmente com o ficheiro e o texto disponíveis.

As instruções de preenchimento estão em `backend/src/main/resources/prompts/`. Cada pedido combina `invoice-autofill-system.txt` (regras gerais e classificação) com uma de duas mensagens. Quando há texto, `invoice-autofill-user.txt` recebe os campos pedidos, o texto, o nome do ficheiro quando disponível e o catálogo SNC apenas para classificação. Quando a extração termina sem texto, `invoice-filename-user.txt` recebe apenas o nome do ficheiro.

## Registar faturas

- **Registar fatura** permite guardar com ou sem ficheiro e com ou sem texto extraído.
- No registo manual ou na revisão, **Guardar** exige o nome do emitente. Pode deixar os restantes campos em branco. Mesmo com todos os dados preenchidos, a fatura fica **Por rever** e continua em **Pendentes**.
- **Aceitar** grava as alterações e passa a fatura a **Aceite**. Preencha o emitente, a data de emissão, um total positivo, a descrição e pelo menos uma categoria válida. A fatura sai de **Pendentes** e permanece em **Todas**.
- Ao editar uma fatura **Aceite**, **Guardar** exige os mesmos dados obrigatórios e mantém o estado **Aceite**. A coluna **Última gravação** regista a data e a hora de cada gravação.
- **Carregar fatura** exige um ficheiro. Reveja o emitente, a identificação fiscal, o número, a data de emissão, o total e a descrição sugeridos. Confirme as categorias selecionadas e complete os dados em falta.
- Use um PDF, JPEG, PNG ou WebP por fatura. Um PDF pode conter várias páginas da mesma fatura. O limite predefinido é 20 MB. Para o alterar, defina `MAX_FILE_MB` e ajuste `MAX_REQUEST_MB` (24 por omissão) para incluir também os campos e a codificação multipart. Em dev, passe as duas variáveis ao serviço `app`.
- Selecione uma ou mais categorias do [Código de Contas SNC](https://diariodarepublica.pt/dr/detalhe/portaria/218-2015-69861874). Escolher uma subcategoria substitui a categoria superior. O valor total não é repartido pelas categorias.
- Abra uma fatura para descarregar o original, editar ou eliminar. Pode retirar o ficheiro e apagar o texto em qualquer edição. A eliminação confirmada remove a fatura, o texto, o anexo e as associações às categorias numa só transação.

## Verificação

Em `backend/`, execute `./mvnw test` com Docker disponível. Os testes usam um PostgreSQL descartável via Testcontainers. Para incluir o teste real de OCR com imagens e PDF, inicie também o serviço local `tesseract` e execute `TEST_LOCAL_OCR=true ./mvnw test`.

Em `frontend/`, execute `npm ci`, `npm run build` e `npx playwright install chromium`. Com o ambiente correspondente em execução, use `npm test` para local ou `CONTIAS_URL=http://127.0.0.1:8093 npm test` para dev. Estes testes criam e eliminam faturas de exemplo. Use uma instância de teste sem dados reais.

As traduções estão em `frontend/src/pt-PT.ts`. As migrações estão em `backend/src/main/resources/db/migration/`.
