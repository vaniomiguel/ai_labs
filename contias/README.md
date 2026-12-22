# Contias

Aplicação autónoma para gerir faturas de compra em euros. Cada instalação usa a sua própria base de dados. Não é necessário configurar a empresa.

**Uso local.** A aplicação não pede autenticação. Qualquer pessoa com acesso pode consultar, alterar e eliminar faturas de forma permanente. Os endereços publicados usam a interface de loopback. Não exponha a aplicação à Internet. Os volumes persistentes não substituem cópias de segurança.

## Ambiente local

Use Docker Compose, Java 25, Maven, Node.js 24 e npm. A partir de `contias/`, inicie o PostgreSQL 17 e o serviço local de OCR.

```sh
docker compose -f compose.local.yaml up -d --build
```

Em dois terminais separados, ambos a partir de `contias/`, execute os comandos seguintes.

**Backend**

```sh
cd backend
mvn spring-boot:run
```

**Frontend**

```sh
cd frontend
npm ci
npm start
```

Abra [Contias local](http://127.0.0.1:4292). O Angular encaminha os pedidos de `/api` para a porta 8092. O perfil predefinido é `local`. O PostgreSQL usa a porta 15442, a base de dados `contias` e o utilizador `contias`. O Flyway aplica as migrações e carrega as categorias no arranque.

Para parar, use Ctrl+C nos dois terminais e execute `docker compose -f compose.local.yaml down` na pasta `contias/`.

## Ambiente dev

A partir de `contias/`, execute `docker compose up -d --build`. Abra [Contias dev](http://127.0.0.1:8093) após o arranque. O Spring Boot serve a aplicação Angular e a API. A base de dados fica na rede interna do Docker e usa um volume diferente do ambiente local.

Use `docker compose logs app` para consultar o arranque e `docker compose down` para parar. Evite a opção `-v`, que elimina os volumes de dados. O perfil `prod` está vazio.

Os ficheiros Compose incluem palavras-passe de desenvolvimento. Para as substituir antes do primeiro arranque, exporte `DB_PASSWORD` nos terminais do Compose e do backend local. Alterar a variável não muda a palavra-passe de uma base de dados já inicializada.

## Extração de texto

O PDFBox lê o texto dos PDF no processo Java. Para imagens e páginas digitalizadas, o Tesseract reconhece texto em português e inglês. Ambos os modos usam a mesma etapa de construção do Docker e processam os documentos localmente.

- No perfil `local` (`OCR_EXECUTION_MODE=docker`), o backend chama `docker compose exec -T` no serviço `tesseract`. O terminal ou IDE precisa de acesso ao Docker. Se iniciar o backend fora de `ai_labs/`, `contias/` ou `contias/backend/`, defina `OCR_COMPOSE_FILE` com o caminho absoluto para `compose.local.yaml`.
- Nos restantes perfis (`OCR_EXECUTION_MODE=native`), o backend executa o Tesseract incluído na própria imagem da aplicação. Não precisa de acesso ao Docker nem de outro serviço.

O formulário envia o ficheiro para extração assim que o seleciona. Em **Carregar fatura**, o formulário aguarda a extração inicial e o preenchimento automático. Nas restantes extrações, pode editar os outros campos enquanto aguarda. **Guardar fatura** fica indisponível durante a extração. Só ao guardar é que a aplicação regista o ficheiro e o texto revisto.

Use **Extrair texto** para repetir a operação, inclusive ao editar uma fatura com ficheiro. Se já existir texto, confirme a substituição ou cancele para manter o conteúdo atual. Reveja o resultado, sobretudo em páginas com texto e imagens. O reconhecimento pode falhar ou interpretar mal os valores.

O backend processa até dois documentos em simultâneo e limita cada pedido de extração a 90 segundos. Se a extração falhar ou não encontrar texto, o formulário avisa e mantém o texto existente. Pode guardar sem texto e voltar a tentar mais tarde.

## Preenchimento automático

Para usar o preenchimento automático, inicie o Ollama e execute `ollama pull qwen3.5:9b` no servidor do modelo. O Spring AI liga-se ao Ollama em `http://localhost:11434` no perfil local e em `http://host.docker.internal:11434` no Compose de desenvolvimento. Para usar outro endereço acessível ao backend, defina `SPRING_AI_OLLAMA_BASE_URL`.

Ao carregar a primeira versão do ficheiro em **Carregar fatura**, a aplicação envia o texto extraído ao modelo com os nomes dos seis campos. Sem texto, não há pedido ao modelo. Se a análise falhar, um aviso indica que pode preencher os campos manualmente. O ficheiro e o texto ficam disponíveis no formulário. Substituir o ficheiro ou repetir a extração não volta a chamar o modelo.

## Registar faturas

- **Registar fatura** permite guardar com ou sem ficheiro e com ou sem texto extraído.
- **Carregar fatura** exige um ficheiro. Reveja o emitente, a identificação fiscal, o número, a data de emissão, o total e a descrição sugeridos. Complete os dados em falta e escolha as categorias manualmente.
- Use um PDF, JPEG, PNG ou WebP por fatura. Um PDF pode conter várias páginas da mesma fatura. O limite predefinido é 20 MB. Para o alterar, defina `MAX_FILE_MB` e ajuste `MAX_REQUEST_MB` (24 por omissão) para incluir também os campos e a codificação multipart. Em dev, passe as duas variáveis ao serviço `app`.
- Selecione uma ou mais categorias do [Código de Contas SNC](https://diariodarepublica.pt/dr/detalhe/portaria/218-2015-69861874). Escolher uma subcategoria substitui a categoria superior. O valor total não é repartido pelas categorias.
- Abra uma fatura para descarregar o original, editar ou eliminar. Pode retirar o ficheiro e apagar o texto em qualquer edição. A eliminação confirmada remove a fatura, o texto, o anexo e as associações às categorias numa só transação.

## Verificação

Em `backend/`, execute `mvn test` com Docker disponível. Os testes usam um PostgreSQL descartável via Testcontainers. Para incluir o teste real de OCR com imagens e PDF, inicie também o serviço local `tesseract` e execute `TEST_LOCAL_OCR=true mvn test`.

Em `frontend/`, execute `npm ci`, `npm run build` e `npx playwright install chromium`. Com o ambiente correspondente em execução, use `npm test` para local ou `CONTIAS_URL=http://127.0.0.1:8093 npm test` para dev. Estes testes criam e eliminam faturas de exemplo. Use uma instância de teste sem dados reais.

As traduções estão em `frontend/src/pt-PT.ts`. As migrações estão em `backend/src/main/resources/db/migration/`.
