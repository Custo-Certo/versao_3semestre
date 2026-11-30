# Custo Certo: Desktop (JavaFX)

Interface gráfica em Java do Custo Certo, para o **3º semestre de 2026**.
Atende aos requisitos das matérias de **Programação Orientada a Objetos**
(Prof. Sérgio Furgeri) e **Banco de Dados** (Prof. Marlon).

Este é o projeto principal do semestre. O servidor Java, o painel web e o firmware
da balança estão neste mesmo repositório, nas pastas `servidor-java`, `public` e
`firmware`. O desktop abre sem eles; só a leitura do peso depende do servidor.

---

## O que o sistema faz

| Módulo | O que entrega |
|---|---|
| **Login e perfis** | senha protegida por PBKDF2, auditoria de tentativas, menu montado pelas permissões |
| **Usuários** | cadastro, edição, redefinição de senha e inativação — só para o administrador |
| **Estoque** | insumos, compras, retiradas, alertas de nível e de validade |
| **Dashboard** | faturamento, CMV, margem, perdas, cobertura e curva ABC |
| **Balança** | peso em tempo real, tara, retirada avulsa e montagem da receita ao vivo |
| **Receitas** | receitas pesadas, com CMV real, estorno e histórico |
| **Ficha Técnica** | o que a cafeteria vende e quanto cada produto custa |
| **Vendas** | registro do faturamento, sem o qual não existe margem |
| **Margem e Desperdício** | engenharia de cardápio e consumo teórico × real, com exportação em CSV |
| **Evolução de Preços** | variação do custo de aquisição ao longo do tempo |

O indicador central, o **CMV**, é calculado sobre vendas reais e fichas
técnicas e, nas receitas, sobre o que foi pesado. Até o semestre passado ele era exibido como 28,6% fixos, porque a
receita era estimada multiplicando o próprio custo por 3,5: os dois lados da
divisão eram a mesma grandeza e o resultado nunca mudava.

---

## Decisões de arquitetura

| Decisão | Escolha | Por quê |
|---|---|---|
| Acesso a dados (D1) | JDBC direto no MySQL | O requisito da POO pede que o sistema Java manipule o banco e acesse pela rede local. |
| Interface (D7) | JavaFX | Sucessor do Swing, com estilização por CSS. Entra como dependência do Maven, sem SDK para instalar. |
| Build | Maven, via wrapper | Resolve o driver JDBC e o JavaFX sozinho e gera o Javadoc em um comando. |
| Balança | Leitura via servidor | O ESP32 envia o peso para o servidor Java; o app lê o peso ao vivo em `GET /balanca/peso` e zera com `POST /balanca/tara`. |

Detalhes em [`docs/arquitetura.md`](../docs/arquitetura.md).

---

## O que é preciso ter instalado

- **JDK 21 ou superior** — `java -version` para conferir.
- **MySQL 8.4**, ligado nesta máquina ou em outra da rede local.
- Mais nada. O Maven, o JavaFX e o driver JDBC são baixados automaticamente.

---

## MySQL

O banco pode ficar nesta máquina (`localhost`) ou na máquina servidora da rede.
Para criar a conta `custocerto`, usada pelas estações, veja
[`docs/operacao-rede.md`](../docs/operacao-rede.md). A senha não é versionada: peça
a quem administra o servidor.

> **Antes de qualquer coisa, ligue o banco.** Sem ele, a aplicação abre, mas o
> login não funciona.

---

## Como rodar, passo a passo

### 1. Ligar o banco

Inicie o MySQL desta máquina, ou confirme que o da máquina servidora está no ar.

### 2. Criar o banco (só na primeira vez, ou em outra máquina)

Execute os cinco scripts **nesta ordem**, pelo Prompt de Comando ou pelo Git Bash
(no PowerShell o sinal `<` não funciona):

```bash
mysql -u root -p --default-character-set=utf8mb4 < src/main/resources/sql/01_schema_usuarios.sql
mysql -u root -p --default-character-set=utf8mb4 < src/main/resources/sql/02_schema_insumos.sql
mysql -u root -p --default-character-set=utf8mb4 < src/main/resources/sql/03_schema_receitas_vendas.sql
mysql -u root -p --default-character-set=utf8mb4 < src/main/resources/sql/03_schema_receitas.sql
mysql -u root -p --default-character-set=utf8mb4 < src/main/resources/sql/04_carga_execucoes_receita.sql
```

Eles criam as oito tabelas e carregam os dados iniciais. Podem ser executados mais
de uma vez sem duplicar nada, porque usam `INSERT IGNORE` com `id` explícito. O
script 04 é para um banco novo: não o execute em um banco já em uso.

### 3. Apontar para o servidor certo

Copie o exemplo e preencha:

```bash
cp config.properties.example config.properties     # Git Bash
copy config.properties.example config.properties   # Prompt / PowerShell
```

- Desenvolvendo sozinho: `db.host=localhost`
- Demonstrando o acesso via rede local: `db.host=` o IP da máquina que estiver
  servindo o banco (confirme com `ipconfig`, porque o IP muda de rede para rede)
- `balanca.url=` o endereço do **servidor** da balança, com o caminho `/balanca`.
  A balança (ESP32) envia o peso ao servidor Java, e o app lê o peso ao vivo de
  lá. Aponte para o mesmo servidor do banco: `http://localhost:3000/balanca`
  (sozinho) ou `http://<IP do servidor>:3000/balanca` na rede local (o mesmo IP
  usado no `db.host`).

O `config.properties` está no `.gitignore` — a sua senha não vai para o repositório.

### 4. Conferir o ambiente antes de apresentar

```bash
mvnw.cmd exec:java -Dexec.mainClass=br.com.custocerto.util.DiagnosticoAmbiente
```

Testa a configuração, a conexão, cinco cenários de login, os indicadores
financeiros do período, a variância por insumo e o rollback de uma transação
impossível. Se tudo sair com `OK`, a apresentação está segura.

### 5. Executar

```bash
mvnw.cmd javafx:run     # Windows
./mvnw javafx:run       # Git Bash / Linux / macOS
```

No Windows, o `abrir-sistema.bat` também abre o sistema. Ele liga o MySQL se achar
`%USERPROFILE%\MySQL\iniciar-mysql.bat` ou o arquivo indicado na variável
`CUSTOCERTO_MYSQL`. Sem eles, avisa e abre o sistema mesmo assim.

### Executável para Windows

Duplo clique em `gerar-executavel.bat`. Ele gera, em `target/executavel/`:

- `Custo Certo/Custo Certo.exe`: o programa, com o Java embutido. Quem recebe não
  precisa instalar Java nem Maven.
- `Custo-Certo-Windows.zip`: a mesma pasta compactada, para publicar em
  **Releases** no GitHub. O zip não leva o `config.properties` de ninguém.
- `Custo-Certo-Windows-PRONTO.zip`: só é gerado se houver um `config.properties`
  na pasta. Leva a senha do banco e **não deve ser publicado**. Uma cópia vai para a
  Área de Trabalho como `Custo Certo - App.zip`.

Quem baixa o zip copia `config.properties.example` para `config.properties`, na
mesma pasta do `.exe`, e preenche a conexão. As instruções vão junto, no
`LEIA-ME.txt`. Precisa de um JDK 21 ou mais novo para gerar.

---

## Abrindo no Eclipse

**File → Import → Maven → Existing Maven Projects**, apontando para a pasta
`desktop` — não para a raiz do repositório, que não tem `pom.xml`.

Dois cuidados:

**O Eclipse precisa rodar sobre JDK 21 ou superior.** Confira em
*Window → Preferences → Java → Installed JREs*.

**Para executar, use a classe `Launcher`**, não a `App`:
*Botão direito em `Launcher.java` → Run As → Java Application*

A `App` estende `Application`, e a JVM recusa iniciar uma classe assim quando o
JavaFX está no classpath em vez do module path — o erro é *"JavaFX runtime
components are missing"*. A `Launcher` não estende nada, então a verificação não
se aplica. Pela linha de comando o `mvnw javafx:run` continua valendo.

Passo a passo detalhado em
[`docs/como-abrir-no-eclipse.md`](../docs/como-abrir-no-eclipse.md).

---

## Contas cadastradas pelo script

| E-mail | Senha | Perfil | Situação |
|---|---|---|---|
| `admin@custocerto.com.br` | `admin123` | Administrador | ativa |
| `denilson@letscoffee.com.br` | `gestor123` | Gestor | ativa |
| `marina@letscoffee.com.br` | `operador123` | Operador | ativa |
| `rafael@letscoffee.com.br` | `operador123` | Operador | ativa |
| `camila@letscoffee.com.br` | `gestor123` | Gestor | **inativa** |

**As senhas não estão gravadas em texto puro.** Cada linha guarda um `salt`
aleatório e o hash PBKDF2-HMAC-SHA256 com 210.000 iterações. Para trocar uma
senha pela linha de comando:

```bash
mvnw.cmd exec:java -Dexec.mainClass=br.com.custocerto.util.GeradorDeSenhas -Dexec.args="novaSenha"
```

---

## Arquitetura em camadas

```
  view       11 telas JavaFX, sem SQL nem regra de negócio
    |
  service    regras: validação, senha, log, análise de margem
    |
  dao        único lugar com SQL · ConexaoMySQL abre a conexão JDBC
    |
  model      dados que trafegam entre as camadas
  util       senha, sessão, configuração, versão, diagnóstico
```

60 classes, cerca de 14,1 mil linhas. Cada camada só conhece a de baixo: a tela não
sabe que existe MySQL, e se o banco mudar, só o pacote `dao` é reescrito.

Detalhamento — incluindo onde os conceitos de OO aparecem e por quê — em
[`docs/arquitetura.md`](../docs/arquitetura.md).

---

## Banco de dados

Oito tabelas em InnoDB e utf8mb4, com **29 restrições** declaradas:

| Tabela | O que guarda | Linhas na carga |
|---|---|---|
| `usuarios` | contas de acesso | 5 |
| `log_acesso` | tentativas de login, aceitas e recusadas | 6 |
| `ingredientes` | estoque ativo | 8 |
| `movimentacoes_estoque` | entradas e saídas | 10 |
| `receitas` | o que a cafeteria vende | 6 |
| `receita_ingredientes` | ficha técnica (N:M) | 22 |
| `vendas` | faturamento | 12 |
| `execucoes_receita` | receitas pesadas na balança | 5 |

Todas com o mínimo de 5 linhas exigido pela matéria. O DER, o dicionário de
dados e a lista completa de restrições estão em
[`docs/modelo-de-dados.md`](../docs/modelo-de-dados.md).

---

## Documentação Javadoc

```bash
mvnw.cmd javadoc:javadoc
```

O HTML sai em `target/reports/apidocs/index.html`. A cópia publicada fica em
[`docs/javadoc`](../docs/javadoc).

---

## Roteiro sugerido para a apresentação

**Parte 1 — o banco é real** (2 min)

1. Abrir o console do MySQL e rodar `SHOW TABLES;`: oito tabelas.
2. Rodar a consulta de restrições da seção 4 do
   [modelo de dados](../docs/modelo-de-dados.md): 29 restrições declaradas.

**Parte 2 — perfis de acesso** (3 min)

3. Entrar como **administrador**. Mostrar que o menu tem Usuários e as Análises.
4. Sair e entrar como **operador** (`marina@letscoffee.com.br`). O menu encolhe:
   sem Dashboard, sem Ficha Técnica, sem Análises, sem Usuários.
5. Tentar a senha errada, e depois a conta inativa da Camila.
6. Voltar ao console e rodar
   `SELECT * FROM log_acesso ORDER BY id DESC LIMIT 5;` — as tentativas que
   acabaram de acontecer estão lá, inclusive a recusada.

**Parte 3 — o que o sistema descobre** (5 min)

> As vendas e as saídas da carga inicial são de julho e agosto de 2026. Se estiverem
> fora do período da tela, registre vendas e pesagens recentes antes de apresentar.

7. Abrir **Ficha Técnica**. Mostrar o custo do cappuccino somado a partir dos
   insumos. Editar o preço do café no Estoque e voltar: a margem mudou sozinha.
8. Abrir **Margem e Desperdício**. Os quadrantes classificam o cardápio conforme as
   vendas do período escolhido.
9. Descer até **Consumo Teórico × Real**. É o ponto alto: o sistema aponta, por
   insumo e em reais, a diferença entre o que as vendas pediam e o que a balança
   pesou. Explicar que a maioria dos sistemas comerciais só consegue estimar isso,
   porque não mede o consumo real.
10. Mostrar o aviso de "sem baixa registrada" nos insumos sem pesagem e explicar que
    exibir 100% de variância neles seria mentira.
11. Na tela **Balança**, iniciar uma receita, pesar os ingredientes e finalizar,
    mostrando o CMV real.

**Se perguntarem sobre segurança:** mostrar a coluna `senha_hash` no banco, e
explicar o `PreparedStatement` em todos os DAOs.

---

## O que ainda falta

- Remover o campo de digitação do peso das telas Balança e Receitas: o peso deve vir
  sempre da balança.
- Lotes de validade como entidade, o que destravaria a baixa por FIFO.

A lista completa está na seção 9 de
[`docs/arquitetura.md`](../docs/arquitetura.md).
