<div align="center">

<img src="./.github/banner.svg" alt="Custo Certo" width="320"/>

### Custo Certo

*Balança inteligente e gestão de insumos, custos e CMV para a cafeteria Let’s Coffee.*

<br/>

[![Java](https://img.shields.io/badge/Java-21%2B-E76F00?style=flat-square&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![JavaFX](https://img.shields.io/badge/JavaFX-21-1F8AC0?style=flat-square)](https://openjfx.io/)
[![MySQL](https://img.shields.io/badge/MySQL-8.4-4479A1?style=flat-square&logo=mysql&logoColor=white)](https://www.mysql.com/)
[![Maven](https://img.shields.io/badge/Maven-wrapper-C71A36?style=flat-square&logo=apachemaven&logoColor=white)](https://maven.apache.org/)

</div>

---

## O projeto

O Custo Certo é o Projeto Integrador do 3º semestre de Análise e Desenvolvimento
de Sistemas da **FATEC Indaiatuba** (2026). Ele mede o consumo real de insumos em
uma balança conectada, dá baixa no estoque e calcula o CMV de cada produto.

A versão web do 2º semestre fica guardada em
[`Project_Custo_Certo`](https://github.com/Custo-Certo/Project_Custo_Certo) e não
é necessária para rodar este projeto.

---

## O que há neste repositório

| Pasta | Conteúdo |
|---|---|
| [`desktop/`](desktop) | aplicação desktop em Java 21 e JavaFX, com acesso ao MySQL por JDBC |
| [`desktop/src/main/resources/sql/`](desktop/src/main/resources/sql) | scripts do banco `custo_certo` |
| [`servidor-java/`](servidor-java) | servidor em Java (Javalin) que recebe o peso da balança e serve o painel web |
| [`public/`](public) | painel web servido pelo servidor Java |
| [`firmware/`](firmware) | firmware do ESP32 com o módulo HX711 (PlatformIO) |
| [`docs/`](docs) | documentação do projeto |

---

## Arquitetura

```
  Balança (ESP32 + HX711)
      |
      |  POST /balanca/peso, cerca de 10 vezes por segundo
      v
  Servidor Java (porta 3000)  <-----  Painel web (navegador)
      ^
      |  GET /balanca/peso, a cada 400 ms
      |  POST /balanca/tara
      |
  Aplicação desktop (JavaFX)

  O servidor Java e a aplicação desktop acessam, por JDBC,
  o mesmo banco MySQL custo_certo (porta 3306).
```

A balança não conversa diretamente com as estações: ela envia o peso ao servidor
Java, e a aplicação desktop consulta esse servidor. Como o desktop e o servidor
usam o mesmo banco, uma receita iniciada no painel aparece no desktop e
vice-versa. Só a máquina servidora recebe conexões, nas portas 3306 e 3000.

A aplicação desktop tem 60 classes, divididas em camadas:

| Pacote | Classes | Papel |
|---|---|---|
| `view` | 14 | telas JavaFX, sem SQL |
| `service` | 12 | regras de negócio, validações e cliente da balança |
| `dao` | 9 | acesso ao banco, com o SQL das telas e dos serviços |
| `model` | 17 | entidades do domínio, sem banco nem tela |
| `util` | 6 | senha, sessão, configuração, versão e diagnóstico |
| raiz | 2 | `App` e `Launcher` |

---

## O que o sistema faz

- **Login e perfis:** Administrador, Gestor e Operador, com senha protegida por
  PBKDF2, registro das tentativas em `log_acesso` e menu montado pelo perfil.
- **Dashboard:** faturamento, CMV, margem, perdas, cobertura do estoque e curva ABC.
- **Balança:** peso em tempo real, tara, retirada avulsa e montagem da receita ao vivo.
- **Estoque:** insumos, compras, retiradas e alertas de nível baixo e de validade.
- **Vendas:** registro do faturamento com o preço praticado.
- **Receitas:** execução de receitas pesadas, com CMV real, estorno e histórico.
- **Ficha técnica:** produtos do cardápio, com custo pelo preço atual dos insumos.
- **Margem e desperdício:** engenharia de cardápio e consumo teórico × real, com
  exportação em CSV.
- **Evolução de preços:** variação do preço pago em cada compra.
- **Usuários:** cadastro, edição, redefinição de senha e inativação de contas.

---

## Como rodar

É preciso ter **JDK 21 ou superior** e **MySQL 8.4**. O Maven, o JavaFX e o driver
JDBC são baixados automaticamente.

### 1. Criar o banco

Com o MySQL ligado, no Prompt de Comando ou no Git Bash, a partir da pasta
`desktop/src/main/resources/sql`, execute os cinco scripts nesta ordem:

```bash
mysql -u root -p --default-character-set=utf8mb4 < 01_schema_usuarios.sql
mysql -u root -p --default-character-set=utf8mb4 < 02_schema_insumos.sql
mysql -u root -p --default-character-set=utf8mb4 < 03_schema_receitas_vendas.sql
mysql -u root -p --default-character-set=utf8mb4 < 03_schema_receitas.sql
mysql -u root -p --default-character-set=utf8mb4 < 04_carga_execucoes_receita.sql
```

No PowerShell o sinal `<` não funciona.

Eles criam as oito tabelas e fazem a carga inicial, com no mínimo cinco linhas em
cada uma. O script 04 é para um banco novo: não o execute em um banco já em uso.

### 2. Configurar a conexão

Na pasta `desktop`, copie `config.properties.example` para `config.properties` e
preencha:

```properties
db.host=localhost
db.usuario=root
db.senha=SUA_SENHA_DO_MYSQL
balanca.url=http://localhost:3000/balanca
```

Para acessar pela rede local, troque `localhost` pelo IP da máquina servidora e
use a conta do banco criada para a rede. O `config.properties` não é versionado.

### 3. Abrir o sistema

Na pasta `desktop`:

```bash
mvnw.cmd javafx:run      # Windows
./mvnw javafx:run        # Git Bash, Linux ou macOS
```

Para abrir pelo Eclipse, execute a classe `Launcher`.

### 4. Balança (opcional)

O sistema abre sem ela. Para usá-la, veja
[`servidor-java/README.md`](servidor-java/README.md) e
[`docs/operacao-rede.md`](docs/operacao-rede.md).

### Contas de teste

| E-mail | Senha | Perfil |
|---|---|---|
| `admin@custocerto.com.br` | `admin123` | Administrador |
| `denilson@letscoffee.com.br` | `gestor123` | Gestor |
| `marina@letscoffee.com.br` | `operador123` | Operador |

---

## Executável para Windows

O script `desktop/gerar-executavel.bat` gera o `Custo Certo.exe` com o Java
embutido, em `desktop/target/executavel`. O pacote `Custo-Certo-Windows.zip` não
leva a configuração de ninguém. O `Custo-Certo-Windows-PRONTO.zip` leva o
`config.properties` da máquina, com a senha do banco, e **não deve ser publicado**.

---

## Javadoc

Na pasta `desktop`:

```bash
mvnw.cmd javadoc:javadoc
```

A documentação é gerada em `desktop/target/reports/apidocs/index.html`. A cópia
em HTML fica em [`docs/javadoc`](docs/javadoc) e pode ser lida em
<https://custo-certo.github.io/versao_3semestre/javadoc/>.

---

## Versões

O projeto segue o versionamento semântico (MAIOR.MENOR.CORREÇÃO).

| Versão | Tipo | Conteúdo |
|---|---|---|
| `v2.0.0` | MAJOR | aplicação desktop e servidor em Java, no lugar da versão web |
| `v2.1.0` | MINOR | exportação da tela Margem e Desperdício em CSV |
| `v2.1.1` | PATCH | rodapé mostra a versão lida do `pom.xml` |
| `v2.2.0` | MINOR | receita montada na tela Balança, pesagem de líquidos e pacote do executável já configurado |

A tag `v1.0.0` permanece apenas como registro.

---

## Documentação

| Documento | Para quê |
|---|---|
| [Como abrir no Eclipse](docs/como-abrir-no-eclipse.md) | clonar, importar e rodar |
| [README do app desktop](desktop/README.md) | detalhes da aplicação e roteiro de apresentação |
| [Operação e rede](docs/operacao-rede.md) | subir o servidor, o banco e a balança na rede local |
| [Servidor Java](servidor-java/README.md) | como rodar o servidor e as rotas |
| [Arquitetura](docs/arquitetura.md) | camadas, orientação a objetos e acesso pela rede, entrega de POO |
| [Modelo de dados](docs/modelo-de-dados.md) | DER, dicionário e restrições, entrega de Banco de Dados |
| [Javadoc](https://custo-certo.github.io/versao_3semestre/javadoc/) | documentação gerada do código |
| [Decisões da migração](docs/decisoes-da-migracao.html) | registro histórico do início do semestre |

---

## Equipe

Projeto desenvolvido por estudantes da **FATEC Indaiatuba**:

<div align="center">

| Integrantes |
|:---|
| Gabriel Costa Marchezoni |
| Gustavo Kauhan Costa e Silva |
| Lucas Tsai Strinta |
| Vinícius Sterza de Castro |
| Warley Alves de Almeida |

</div>

---

<div align="center">
<sub>FATEC Indaiatuba · Análise e Desenvolvimento de Sistemas · Projeto Integrador</sub>
</div>
