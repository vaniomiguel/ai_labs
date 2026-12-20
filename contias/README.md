# Contias

Aplicação autónoma para gerir faturas de compra em euros. Cada instalação usa a sua própria base de dados. Não é necessário configurar a empresa.

**Uso local.** A aplicação não pede autenticação. Qualquer pessoa com acesso pode consultar, alterar e eliminar faturas de forma permanente. Os endereços publicados usam a interface de loopback. Não exponha a aplicação à Internet. Os volumes persistentes não substituem cópias de segurança.

## Ambiente local

Use Docker Compose, Java 25, Maven, Node.js 24 e npm. A partir de `contias/`, inicie o PostgreSQL 17.

```sh
docker compose -f compose.local.yaml up -d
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

## Registar faturas

- **Registar fatura** permite guardar com ou sem ficheiro e com ou sem texto extraído.
- **Carregar fatura** exige um ficheiro e texto não vazio. Cole o texto disponível e preencha os restantes campos manualmente. Não há OCR.
- Use um PDF, JPEG, PNG ou WebP por fatura. Um PDF pode conter várias páginas da mesma fatura. O limite predefinido é 20 MB. Para o alterar, defina `MAX_FILE_MB` e ajuste `MAX_REQUEST_MB` (24 por omissão) para incluir também os campos e a codificação multipart. Em dev, passe as duas variáveis ao serviço `app`.
- Selecione uma ou mais categorias do [Código de Contas SNC](https://diariodarepublica.pt/dr/detalhe/portaria/218-2015-69861874). Escolher uma subcategoria substitui a categoria superior. O valor total não é repartido pelas categorias.
- Abra uma fatura para descarregar o original, editar ou eliminar. Pode retirar o ficheiro e apagar o texto em qualquer edição. A eliminação confirmada remove a fatura, o texto, o anexo e as associações às categorias numa só transação.

## Verificação

Em `backend/`, execute `mvn test` com Docker disponível. Os testes usam um PostgreSQL descartável via Testcontainers.

Em `frontend/`, execute `npm ci`, `npm run build` e `npx playwright install chromium`. Com o ambiente correspondente em execução, use `npm test` para local ou `CONTIAS_URL=http://127.0.0.1:8093 npm test` para dev. Estes testes criam e eliminam faturas de exemplo. Use uma instância de teste sem dados reais.

As traduções estão em `frontend/src/pt-PT.ts`. As migrações estão em `backend/src/main/resources/db/migration/`.
