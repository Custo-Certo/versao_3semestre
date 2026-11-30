# Arquitetura do sistema: Custo Certo

Documento de entrega da matéria de **Programação Orientada a Objetos**
(Prof. Sérgio Furgeri).

Descreve como o sistema está organizado em camadas, o que cada uma faz, como a
aplicação Java manipula o banco de dados pela rede local, e onde encontrar a
documentação Javadoc.

---

## 1. Visão geral

O Custo Certo é composto por quatro peças, todas neste repositório, que
compartilham um banco de dados MySQL:

| Peça | Pasta | O que é |
|---|---|---|
| **App desktop** | `desktop/` | interface Java/JavaFX, acesso ao MySQL por JDBC |
| **Servidor Java** | `servidor-java/` | Javalin na porta 3000: recebe o peso da balança e serve o painel |
| **Painel web** | `public/` | páginas servidas pelo servidor Java |
| **Balança** | `firmware/` | ESP32 + célula de carga com HX711 |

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
  o mesmo banco MySQL custo_certo (porta 3306, 8 tabelas).
```

O app desktop abre e funciona sem o servidor Java; o que depende dele é a leitura
do peso. Como os dois gravam no mesmo banco, uma receita iniciada no painel
aparece no desktop e vice-versa.

### O caminho do peso

A balança não conversa com as estações. O ESP32 envia a leitura ao servidor, que
guarda a última em memória e devolve, na própria resposta, se há tara pendente. O
desktop consulta o servidor no endereço configurado em `balanca.url`:

```
POST /balanca/peso   o ESP32 envia o peso e recebe o pedido de tara
GET  /balanca/peso   o desktop lê o último peso recebido
POST /balanca/tara   o desktop pede a tara, cumprida na leitura seguinte
```

Duas consequências práticas:

1. **A estação e a balança fazem apenas conexões de saída.** As máquinas do grupo
   não têm privilégio de administrador para abrir portas de entrada. Só a máquina
   servidora recebe conexões, nas portas 3306 e 3000.
2. **A leitura volta sozinha.** Se o servidor cair, o `BalancaClient` continua
   tentando e retoma quando ele responde.

---

## 2. As camadas do app desktop

A aplicação Java tem **60 classes**, cerca de 14,1 mil linhas: 58 em cinco pacotes,
mais `App` e `Launcher` no pacote raiz. Cada camada só conhece a de baixo, e o
`model` é compartilhado por todas:

```
  view (14)    TelaLogin · TelaPrincipal                 telas JavaFX
               PaginaDashboard · PaginaBalanca           sem SQL, sem regra
               PaginaEstoque · PaginaVendas
               PaginaReceitas · PaginaFichaTecnica
               PaginaMargem · PaginaEvolucao
               PaginaUsuarios
               Dialogos · Formatos · Icones
                       │
                       ▼
  service (12) AutenticacaoService · UsuarioService      regras de negócio,
               EstoqueService · FichaTecnicaService      validação, tradução
               VendaService · ExecucaoReceitaService     de erro do banco
               AnaliseService · BalancaClient
               + 4 exceções de negócio
                       │
                       ▼
  dao (9)      UsuarioDAO · LogAcessoDAO                 o ÚNICO lugar com SQL
               IngredienteDAO · MovimentacaoDAO
               ReceitaDAO · VendaDAO
               ExecucaoReceitaDAO · IndicadoresDAO
               ConexaoMySQL                              abre a conexão JDBC
                       │
                       ▼
  model (17)   Usuario · Perfil                          dados que trafegam;
               Ingrediente · Unidade                     sem banco, sem tela
               Movimentacao · TipoMovimentacao
               Receita · ItemFicha · Venda
               ExecucaoReceita · ItemExecucao
               Periodo · ResumoEstoque · ResumoFinanceiro
               IndicadorInsumo · VarianciaInsumo
               DesempenhoProduto

  util (6)     SenhaUtil · Sessao · ConfiguracaoBanco
               GeradorDeSenhas · DiagnosticoAmbiente · Versao
```

### O que cada camada pode e não pode fazer

| Camada | Faz | Não faz |
|---|---|---|
| `view` | monta a tela, lê o formulário, exibe mensagem | não escreve SQL, não valida regra de negócio |
| `service` | valida, aplica regra, traduz `SQLException` em mensagem | não conhece JavaFX, não escreve SQL |
| `dao` | escreve SQL, converte `ResultSet` em objeto | não decide regra, não fala com a tela |
| `model` | guarda, transporta e **deriva** dados | não conhece banco nem tela |

A regra prática: **a tela não sabe que existe MySQL.** Se o banco fosse trocado,
só o pacote `dao` seria reescrito. E a exceção que a tela recebe nunca carrega
texto de erro do MySQL — sempre uma frase que a pessoa entende.

### Uma separação que vale explicar: `IndicadoresDAO` e `AnaliseService`

Os indicadores de negócio são o pedaço mais interessante do sistema, e o trabalho
foi dividido entre duas camadas por um critério claro:

- **`IndicadoresDAO`** faz o que o banco faz bem: somar, agrupar, cruzar tabelas.
  As consultas ali cruzam vendas, fichas técnicas e movimentações, com junções à
  esquerda para que um insumo sem movimento ainda apareça na lista.
- **`AnaliseService`** faz o que exige olhar o conjunto inteiro. A curva ABC
  precisa da lista ordenada e do percentual acumulado; a engenharia de cardápio
  precisa das médias do próprio cardápio para saber o que é "margem alta" naquele
  contexto. Nenhuma das duas caberia em SQL sem ficar ilegível.

---

## 3. Orientação a objetos na prática

### Encapsulamento

Todos os modelos têm atributos privados com acesso por getters e setters. A senha
nunca é atributo: o que existe são `senhaHash` e `salt`, e a senha em texto puro
não passa da camada de serviço.

### Objetos que calculam, e não só carregam

Os modelos do bloco de indicadores não são estruturas de dados passivas — eles
carregam o comportamento que lhes diz respeito:

```java
// VarianciaInsumo sabe julgar a si mesma
public boolean isSemBaixaRegistrada() {
    return teorico.signum() > 0 && real.signum() == 0;
}

public String getClassificacao() {
    if (isSemBaixaRegistrada() || teorico.signum() <= 0) return "sem-dado";
    double absoluto = Math.abs(getPercentual());
    if (absoluto <= LIMITE_BOM) return "bom";
    return absoluto <= LIMITE_TIPICO ? "tipico" : "ruim";
}
```

Isso mantém a tela burra: ela pergunta a classificação e escolhe uma cor, sem
saber que 2% é o limite de uma operação bem controlada.

### Enum com comportamento

`Perfil` não é uma lista de nomes — cada constante carrega as suas permissões:

```java
ADMINISTRADOR("Administrador", true,  true,  true),
GESTOR       ("Gestor",        false, true,  true),
OPERADOR     ("Operador",      false, false, true);
```

A tela não compara nomes de perfil; pergunta ao próprio perfil:

```java
if (usuario.getPerfil().podeGerenciarUsuarios()) {
    adicionarItem("Usuários", "usuarios", new PaginaUsuarios(servicoUsuarios));
}
```

**Incluir um perfil novo não exige mexer em nenhuma tela.** O mesmo vale para
`Unidade` e `TipoMovimentacao`, e para `DesempenhoProduto.Quadrante`, que guarda
junto de cada quadrante a ação recomendada — de modo que a tela exibe a
recomendação sem conhecer engenharia de cardápio.

### Composição

`TelaPrincipal` não herda das páginas: ela as compõe, guardando as instâncias e
trocando o conteúdo da área central. `Receita` compõe uma lista de `ItemFicha` e
soma o próprio custo a partir dela. `ExecucaoReceita` compõe os `ItemExecucao`
pesados e calcula o CMV. `ResumoEstoque` recebe a lista de ingredientes
no construtor e calcula os indicadores em cima dela.

### Herança

Usada onde o framework exige: `App extends Application` e as páginas estendem
`VBox`. As exceções de negócio — `AutenticacaoException`, `EstoqueException`,
`UsuarioException`, `CardapioException` — estendem `Exception` para serem
verificadas em tempo de compilação: quem chama um serviço é **obrigado** a
decidir o que fazer se ele falhar.

### Polimorfismo

Cada página é um `javafx.scene.Node`, e `TelaPrincipal` as trata todas do mesmo
jeito ao montar o menu, sem saber qual é qual.

### Injeção de dependência e imutabilidade

Os serviços recebem os DAOs pelo construtor, o que permite substituí-los em
testes. `ItemExecucao` é um `record`: um ingrediente pesado não muda depois de
criado.

---

## 4. Acesso ao banco pela rede local

Este é o requisito de *"manipulação de banco de dados e acesso via rede local"*.

### Como a conexão é montada

`ConfiguracaoBanco` lê `desktop/config.properties`, que fica **fora do
versionamento** — cada máquina tem o seu, e nenhuma senha vai para o repositório:

```properties
db.host=192.168.15.5
db.porta=3306
db.nome=custo_certo
db.usuario=custocerto
db.senha=********
balanca.url=http://192.168.15.5:3000/balanca
```

Com isso monta a URL JDBC:

```
jdbc:mysql://192.168.15.5:3306/custo_certo?useSSL=false&serverTimezone=America/Sao_Paulo&connectTimeout=3000
```

Trocar `db.host` de `localhost` para o IP de outra máquina é **tudo** o que é
preciso para o mesmo programa passar a ler o banco pela rede. Nenhuma linha de
código muda.

### O que isso exige do servidor

| Item | Situação |
|---|---|
| `bind-address = 0.0.0.0` no `my.ini` | configurado |
| Conta liberada para acesso remoto | `custocerto@'%'`, com permissão só em `custo_certo` |
| Portas 3306 e 3000 liberadas no firewall | na máquina servidora, conforme [operacao-rede.md](operacao-rede.md) |

### Uma conexão por operação

`ConexaoMySQL.obter()` abre uma conexão nova a cada operação, e todo DAO a fecha
com *try-with-resources*. No servidor Java existe um pool (HikariCP), porque um
servidor HTTP atende muitos pedidos ao mesmo tempo. No desktop,
uma pessoa por vez, a conexão curta é mais simples e não deixa conexão pendurada
se a rede cair.

### Transação onde ela importa

Três operações não são atômicas por natureza e ficam dentro de uma transação:

- **Movimentar estoque** soma ou subtrai o saldo em `ingredientes` *e* grava a
  linha em `movimentacoes_estoque`. `MovimentacaoDAO` usa `SELECT ... FOR UPDATE`
  para travar a linha do insumo enquanto o saldo é recalculado, com `rollback` se
  qualquer passo falhar. Sem isso, duas retiradas simultâneas poderiam deixar o
  estoque negativo.
- **Gravar uma ficha técnica** insere a receita, lê o id gerado e só então insere
  os itens que apontam para ele. `ReceitaDAO` faz os três passos na mesma
  transação, para que nenhum produto fique com a ficha pela metade.
- **Pesar um ingrediente de receita** baixa o saldo e grava a saída, com o preço do
  momento e o vínculo à execução. `ExecucaoReceitaDAO` trava a linha do insumo e
  desfaz tudo se o saldo não for suficiente.

---

## 5. Segurança

| Medida | Onde | Contra o quê |
|---|---|---|
| `PreparedStatement` em **todas** as consultas | todos os DAOs | injeção de SQL |
| Senha com PBKDF2-HMAC-SHA256, 210.000 iterações, salt por conta | `SenhaUtil` | vazamento do banco não entrega as senhas |
| Comparação de hash em tempo constante | `SenhaUtil.saoIguais` | ataque de temporização |
| Mensagem única para e-mail inexistente e senha errada | `AutenticacaoService` | descobrir quais e-mails existem |
| Registro de toda tentativa, com a máquina de origem | `LogAcessoDAO` | auditoria |
| Conta de aplicação restrita ao esquema `custo_certo` | privilégios do MySQL | sem acesso aos demais bancos do servidor |
| Credenciais fora do versionamento | `config.properties` no `.gitignore` | senha no repositório |
| Menu montado pelas permissões do perfil | `TelaPrincipal` + `Perfil` | operador não alcança telas de gestão |

---

## 6. Regras que ficam na aplicação, não no banco

Quase toda restrição do modelo está declarada no MySQL: são 29. Algumas, porém,
dependem de **quem está usando o sistema** ou do **estado de outras linhas**, e
uma restrição declarativa não alcança isso:

| Regra | Onde | Por quê |
|---|---|---|
| Ninguém inativa a própria conta | `UsuarioService` | sairia do ar no meio da operação |
| Ninguém rebaixa o próprio perfil de administrador | `UsuarioService` | perderia o acesso à tela que está usando |
| O último administrador ativo é intocável | `UsuarioService` | o sistema ficaria sem quem gerencie contas |
| Insumo repetido na mesma ficha é recusado | `FichaTecnicaService` | seriam duas linhas dizendo coisas diferentes |
| Só uma receita aberta por vez | `ExecucaoReceitaDAO` | depende do estado das outras linhas |
| Produto com vendas não é excluído | `FichaTecnicaService` | o banco recusaria; o serviço explica antes |

A terceira e as duas últimas consultam o banco antes de decidir, justamente porque a
resposta depende do estado das outras linhas.

---

## 7. Documentação Javadoc

Todas as classes, métodos públicos e parâmetros estão documentados. Para gerar:

```bash
cd desktop
mvnw.cmd javadoc:javadoc     # Windows
./mvnw javadoc:javadoc       # Git Bash / Linux / macOS
```

O HTML sai em `desktop/target/reports/apidocs/index.html`. A cópia publicada fica
em `docs/javadoc` e pode ser lida em
<https://custo-certo.github.io/versao_3semestre/javadoc/>.

Os comentários explicam **por que** o código é como é, não o que a linha faz — por
que `log_acesso.usuario_id` aceita nulo, por que registrar uma venda não abate o
estoque, por que o custo do produto não é uma coluna.

---

## 8. Aderência aos requisitos das matérias

| Requisito | Onde é atendido |
|---|---|
| Sistema desenvolvido em camadas | 5 pacotes, seção 2 |
| Interface gráfica em Java | JavaFX 21, pacote `view`: 14 classes, com 11 telas |
| Manipulação de banco de dados | pacote `dao`, JDBC com `PreparedStatement` |
| Acesso via rede local | `ConfiguracaoBanco` + conta `custocerto@'%'`, seção 4 |
| Aderente aos requisitos do usuário | autenticação e perfis, estoque, balança, receitas, ficha técnica, vendas, indicadores |
| Aderente aos modelos elaborados | as classes de `model` espelham as tabelas do [modelo de dados](modelo-de-dados.md) |
| Arquitetura do sistema | este documento |
| Documentação Javadoc | seção 7 |
| Modelagem por DER | [modelo-de-dados.md](modelo-de-dados.md) |
| Banco relacional em MySQL | banco `custo_certo`, 8 tabelas |
| Restrições de PK, FK e demais | 29 restrições declaradas, conferidas no banco |
| Mínimo de 5 linhas por tabela | seção 5 do [modelo de dados](modelo-de-dados.md) |

---

## 9. O que ainda não está pronto

- **Peso digitado.** As telas Balança e Receitas ainda têm o campo de digitação do
  peso, herdado do protótipo. O peso deve vir sempre da balança.
- **Insumos contados por unidade** ainda podem ser pesados na tela Balança.
- **Líquidos** são pesados com a aproximação de 1 kg para 1 L, sem densidade.
- **API do servidor Java** sem autenticação e sem HTTPS.
- **Conta `custocerto`** com todos os privilégios no esquema; o ideal é restringi-la a
  `SELECT`, `INSERT`, `UPDATE` e `DELETE`.
- **Testes automatizados** não existem; a verificação é manual e pelo
  `DiagnosticoAmbiente`.
- **Lotes de validade** não são uma entidade, o que impede a baixa por FIFO. Veja
  a seção 7 do [modelo de dados](modelo-de-dados.md).
