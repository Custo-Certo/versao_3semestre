package br.com.custocerto.view;

import br.com.custocerto.model.ExecucaoReceita;
import br.com.custocerto.model.Ingrediente;
import br.com.custocerto.model.ItemExecucao;
import br.com.custocerto.service.BalancaClient;
import br.com.custocerto.service.CardapioException;
import br.com.custocerto.service.EstoqueException;
import br.com.custocerto.service.EstoqueService;
import br.com.custocerto.service.ExecucaoReceitaService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

/**
 * Página da balança: pesa o insumo e, na mesma tela, monta a receita ao vivo.
 *
 * <p>Sem uma receita aberta, a tela faz a <b>retirada avulsa</b> (baixa direta no
 * estoque), como sempre. Ao iniciar uma receita, cada pesagem vira um ingrediente
 * dela: o custo soma ao lado e o CMV aparece ao informar porções e preço. A gestão
 * completa (histórico, editar, excluir) continua no menu Receitas.</p>
 *
 * @author Equipe Custo Certo - FATEC Indaiatuba
 * @version 2.0
 */
public class PaginaBalanca extends VBox {

    /** Cor dos ícones neutros. */
    private static final Color COR_ICONE = Color.web("#8892a4");

    /** Fator de conversão entre kg↔g e L↔ml. */
    private static final BigDecimal MIL = new BigDecimal("1000");

    private final EstoqueService servico;
    private final ExecucaoReceitaService servicoReceitas;
    private final Runnable aoMudarEstoque;

    private final ComboBox<Ingrediente> seletor = new ComboBox<>();
    private final TextField campoPeso = new TextField();
    private final Label unidadeLabel = new Label("kg");
    private final Label pesoGrande = new Label("0,000");
    private final VBox tabelaCusto = new VBox(0);
    private final Label tituloPainelDir = new Label("Tabela de Custo da Porção");
    private final Button confirmar = new Button("Confirmar retirada");

    /** Cliente do fluxo de peso em tempo real vindo do ESP32. */
    private final BalancaClient balanca = new BalancaClient();
    private final Label statusConexao = new Label("Conectando à balança...");
    private final javafx.scene.shape.Circle pontoStatus = new javafx.scene.shape.Circle(4);
    private volatile BigDecimal pesoDoSensor;
    private boolean usandoSensor = true;

    // --- Receita montada na própria tela da balança ---
    /** Receita em andamento, ou {@code null} quando a tela está em retirada avulsa. */
    private ExecucaoReceita receitaAberta;
    private final VBox barraReceita = new VBox(10);
    private final TextField campoNomeReceita = new TextField();
    private final TextField campoPorcoes = new TextField("1");
    private final TextField campoPrecoVenda = new TextField();

    /**
     * Monta a página da balança.
     *
     * @param servico         o serviço de estoque
     * @param servicoReceitas o serviço das receitas pesadas
     * @param aoMudarEstoque  ação executada após uma baixa, para as outras páginas
     */
    public PaginaBalanca(EstoqueService servico, ExecucaoReceitaService servicoReceitas,
                         Runnable aoMudarEstoque) {
        this.servico = servico;
        this.servicoReceitas = servicoReceitas;
        this.aoMudarEstoque = aoMudarEstoque;
        setSpacing(16);

        Label titulo = new Label("Balança");
        titulo.getStyleClass().add("pagina-titulo");
        Label sub = new Label("Pese o insumo — e monte a receita ao vivo");
        sub.getStyleClass().add("pagina-sub");

        // Campos da receita, configurados uma vez (os listeners não podem se repetir).
        campoNomeReceita.setPromptText("Nome da receita (ex.: Cappuccino Especial)");
        campoNomeReceita.getStyleClass().add("campo");
        campoPorcoes.setPrefWidth(64);
        campoPrecoVenda.setPromptText("opcional");
        campoPrecoVenda.setPrefWidth(96);
        campoPorcoes.textProperty().addListener((o, a, b) -> {
            if (receitaAberta != null) {
                renderPainelReceita();
            }
        });
        campoPrecoVenda.textProperty().addListener((o, a, b) -> {
            if (receitaAberta != null) {
                renderPainelReceita();
            }
        });

        barraReceita.getStyleClass().add("cartao-painel");
        barraReceita.setPadding(new Insets(14));

        HBox conteudo = new HBox(14, montarPainelBalanca(), montarPainelCusto());
        conteudo.setAlignment(Pos.TOP_LEFT);
        VBox.setVgrow(conteudo, Priority.ALWAYS);

        getChildren().addAll(new VBox(2, titulo, sub), barraReceita, conteudo);
        atualizar();
        ligarSensor();
    }

    /**
     * Abre o fluxo de peso em tempo real e passa a exibir cada leitura.
     *
     * <p>As leituras chegam em uma thread de rede, então a atualização da tela é
     * devolvida à thread do JavaFX por {@link javafx.application.Platform#runLater}.</p>
     */
    private void ligarSensor() {
        balanca.conectar(
                leitura -> javafx.application.Platform.runLater(() -> {
                    pesoDoSensor = leitura.peso();
                    definirStatus(leitura.online()
                            ? "Leitura ao vivo" : "Balança sem enviar leitura",
                            leitura.online());
                    if (usandoSensor) {
                        recalcular();
                    }
                }),
                conectado -> javafx.application.Platform.runLater(() -> {
                    if (!conectado) {
                        pesoDoSensor = null;
                        definirStatus("Servidor da balança indisponível — use o peso manual", false);
                        if (usandoSensor) {
                            recalcular();
                        }
                    }
                }));
    }

    /**
     * Atualiza o texto e a cor do indicador de conexão.
     *
     * @param texto  a mensagem exibida
     * @param online {@code true} para o indicador verde
     */
    private void definirStatus(String texto, boolean online) {
        statusConexao.setText(texto);
        pontoStatus.setFill(Color.web(online ? "#00a86b" : "#8892a4"));
    }

    /**
     * Encerra a escuta do fluxo de peso.
     */
    public void desligarSensor() {
        balanca.desconectar();
    }

    /**
     * Recarrega insumos e a receita aberta, e redesenha a tela.
     */
    public final void atualizar() {
        Ingrediente selecionado = seletor.getValue();
        seletor.getItems().clear();
        try {
            seletor.getItems().addAll(servico.listarIngredientes());
            if (selecionado != null) {
                for (Ingrediente i : seletor.getItems()) {
                    if (i.getId() == selecionado.getId()) {
                        seletor.setValue(i);
                        break;
                    }
                }
            }
        } catch (EstoqueException e) {
            Dialogos.erro(e.getMessage());
        }

        recarregarReceita();
        renderBarraReceita();
        if (receitaAberta != null) {
            renderPainelReceita();
        }
        recalcular();
    }

    /**
     * Busca a receita em andamento (iniciada aqui ou no painel), já com os itens.
     */
    private void recarregarReceita() {
        try {
            ExecucaoReceita aberta = servicoReceitas.buscarAberta();
            receitaAberta = (aberta == null) ? null : servicoReceitas.buscar(aberta.getId());
        } catch (CardapioException e) {
            receitaAberta = null;
        }
    }

    /**
     * Monta a coluna da esquerda: seleção do insumo, visor e ações.
     *
     * @return o painel da balança
     */
    private VBox montarPainelBalanca() {
        Label rotuloSel = new Label("Ingrediente");
        rotuloSel.getStyleClass().add("cartao-titulo");

        seletor.setPromptText("— Selecione —");
        seletor.setMaxWidth(Double.MAX_VALUE);
        seletor.valueProperty().addListener((o, a, b) -> recalcular());

        VBox cartaoSel = new VBox(8, rotuloSel, seletor);
        cartaoSel.getStyleClass().add("cartao-painel");
        cartaoSel.setPadding(new Insets(16));

        Label lbl = new Label("Peso na balança");
        lbl.getStyleClass().add("visor-rotulo");
        pesoGrande.getStyleClass().add("visor-peso");
        unidadeLabel.getStyleClass().add("visor-unidade");

        statusConexao.getStyleClass().add("visor-status");
        pontoStatus.setFill(COR_ICONE);
        HBox status = new HBox(7, pontoStatus, statusConexao);
        status.setAlignment(Pos.CENTER);

        VBox visor = new VBox(2, lbl, pesoGrande, unidadeLabel, status);
        visor.setAlignment(Pos.CENTER);
        visor.getStyleClass().add("visor");
        visor.setPadding(new Insets(22));

        campoPeso.setPromptText("deixe vazio para usar a balança");
        campoPeso.getStyleClass().add("campo");
        campoPeso.textProperty().addListener((o, a, b) -> {
            usandoSensor = b == null || b.isBlank();
            recalcular();
        });

        Button zerar = new Button("Tarar");
        zerar.getStyleClass().add("botao-secundario");
        zerar.setGraphic(Icones.criar("atualizar", 14, COR_ICONE));
        zerar.setGraphicTextGap(7);
        zerar.setMaxWidth(Double.MAX_VALUE);
        zerar.setOnAction(e -> tarar());

        confirmar.getStyleClass().add("botao-principal");
        confirmar.setMaxWidth(Double.MAX_VALUE);
        confirmar.setDisable(true);
        confirmar.setOnAction(e -> acaoConfirmar());

        HBox.setHgrow(zerar, Priority.ALWAYS);
        HBox.setHgrow(confirmar, Priority.ALWAYS);
        HBox acoes = new HBox(8, zerar, confirmar);

        VBox coluna = new VBox(12, cartaoSel, visor, rotulado("Peso lido", campoPeso), acoes);
        coluna.setPrefWidth(340);
        coluna.setMinWidth(320);
        return coluna;
    }

    /**
     * Monta a coluna da direita (tabela avulsa ou ingredientes da receita).
     *
     * @return o painel da direita
     */
    private VBox montarPainelCusto() {
        tituloPainelDir.getStyleClass().add("cartao-titulo");
        VBox cartao = new VBox(10, tituloPainelDir, tabelaCusto);
        cartao.getStyleClass().add("cartao-painel");
        cartao.setPadding(new Insets(16));
        HBox.setHgrow(cartao, Priority.ALWAYS);
        return cartao;
    }

    // ------------------------------------------------------------ barra da receita

    /**
     * Desenha a barra da receita no topo: iniciar uma, ou acompanhar a aberta.
     */
    private void renderBarraReceita() {
        barraReceita.getChildren().clear();

        if (receitaAberta == null) {
            HBox.setHgrow(campoNomeReceita, Priority.ALWAYS);
            Button iniciar = new Button("Iniciar receita");
            iniciar.getStyleClass().add("botao-principal");
            iniciar.setGraphic(Icones.criar("mais", 14, Color.WHITE));
            iniciar.setGraphicTextGap(7);
            iniciar.setOnAction(e -> iniciarReceita());

            HBox linha = new HBox(10, campoNomeReceita, iniciar);
            linha.setAlignment(Pos.CENTER_LEFT);

            Label dica = new Label("Inicie uma receita para montar item por item — "
                    + "ou faça uma retirada avulsa abaixo.");
            dica.getStyleClass().add("pagina-sub");

            barraReceita.getChildren().addAll(linha, dica);
            return;
        }

        Label selo = new Label("EM ANDAMENTO");
        selo.getStyleClass().addAll("etiqueta", "etiqueta-aviso");
        Label nome = new Label(receitaAberta.getNome());
        nome.getStyleClass().add("cartao-titulo");
        nome.setStyle("-fx-font-size: 16px;");
        Label meta = new Label(receitaAberta.getItens().size() + " ingrediente(s) · custo até agora "
                + Formatos.dinheiro(receitaAberta.getCustoTotal()));
        meta.getStyleClass().add("pagina-sub");
        VBox esquerda = new VBox(3, selo, nome, meta);

        Label lblPor = new Label("Porções");
        lblPor.getStyleClass().add("rotulo-campo");
        Label lblPre = new Label("Preço venda");
        lblPre.getStyleClass().add("rotulo-campo");
        VBox caixaPor = new VBox(3, lblPor, campoPorcoes);
        VBox caixaPre = new VBox(3, lblPre, campoPrecoVenda);

        Button finalizar = new Button("Finalizar receita");
        finalizar.getStyleClass().add("botao-principal");
        finalizar.setOnAction(e -> finalizarReceita());
        Button cancelar = new Button("Cancelar");
        cancelar.getStyleClass().add("botao-secundario");
        cancelar.setOnAction(e -> cancelarReceita());

        Region esp = new Region();
        HBox.setHgrow(esp, Priority.ALWAYS);
        HBox linha = new HBox(12, esquerda, esp, caixaPor, caixaPre, cancelar, finalizar);
        linha.setAlignment(Pos.CENTER_LEFT);
        barraReceita.getChildren().add(linha);
    }

    /**
     * Preenche a coluna da direita com os ingredientes já pesados na receita.
     */
    private void renderPainelReceita() {
        tituloPainelDir.setText("Ingredientes da receita");
        tabelaCusto.getChildren().clear();
        if (receitaAberta == null) {
            return;
        }

        tabelaCusto.getChildren().add(cabecalhoReceita());
        for (ItemExecucao item : receitaAberta.getItens()) {
            tabelaCusto.getChildren().add(linhaReceita(item));
        }
        if (receitaAberta.getItens().isEmpty()) {
            tabelaCusto.getChildren().add(vazio(
                    "Selecione o insumo, pese e clique em Adicionar à receita."));
        }

        Label total = new Label("Custo total dos insumos: "
                + Formatos.dinheiro(receitaAberta.getCustoTotal()));
        total.setStyle("-fx-font-weight: bold; -fx-font-size: 15px;");
        total.setPadding(new Insets(12, 4, 0, 4));
        tabelaCusto.getChildren().add(total);

        BigDecimal preco = lerPreco();
        if (preco != null && preco.signum() > 0) {
            ExecucaoReceita simulada = new ExecucaoReceita();
            simulada.setCustoTotal(receitaAberta.getCustoTotal());
            simulada.setPorcoes(lerPorcoes());
            simulada.setPrecoVenda(preco);
            if (simulada.getCmvPercentual() != null) {
                Label cmv = new Label("CMV " + Formatos.percentual(simulada.getCmvPercentual())
                        + " · margem " + Formatos.dinheiro(simulada.getMargem())
                        + " · por porção " + Formatos.dinheiro(simulada.getCustoPorcao()));
                cmv.getStyleClass().add("pagina-sub");
                cmv.setPadding(new Insets(3, 4, 0, 4));
                tabelaCusto.getChildren().add(cmv);
            }
        }
    }

    /**
     * Monta o cabeçalho da lista de ingredientes da receita.
     *
     * @return a linha de cabeçalho
     */
    private HBox cabecalhoReceita() {
        Label a = new Label("Ingrediente");
        a.setPrefWidth(150);
        Label b = new Label("Qtd × preço");
        HBox.setHgrow(b, Priority.ALWAYS);
        b.setMaxWidth(Double.MAX_VALUE);
        Label c = new Label("Custo");
        c.setPrefWidth(74);
        c.setAlignment(Pos.CENTER_RIGHT);
        Label d = new Label("");
        d.setPrefWidth(30);
        HBox linha = new HBox(8, a, b, c, d);
        linha.getStyleClass().add("tabela-cabecalho");
        linha.setPadding(new Insets(9, 4, 9, 4));
        linha.setAlignment(Pos.CENTER_LEFT);
        return linha;
    }

    /**
     * Monta uma linha de ingrediente pesado, com o botão de estornar.
     *
     * @param item o ingrediente pesado
     * @return a linha montada
     */
    private HBox linhaReceita(ItemExecucao item) {
        Label nome = new Label(item.nomeIngrediente());
        nome.setPrefWidth(150);
        Label qt = new Label(Formatos.quantidadeComUnidade(item.quantidade(), item.unidade().getSigla())
                + " × " + Formatos.dinheiro(item.precoUnitario()));
        HBox.setHgrow(qt, Priority.ALWAYS);
        qt.setMaxWidth(Double.MAX_VALUE);
        Label custo = new Label(Formatos.dinheiro(item.getCusto()));
        custo.setPrefWidth(74);
        custo.setAlignment(Pos.CENTER_RIGHT);

        Button estornar = new Button();
        estornar.getStyleClass().addAll("botao-mini", "botao-mini-perigo");
        estornar.setGraphic(Icones.criar("excluir", 12, COR_ICONE));
        estornar.setOnAction(e -> estornarItemReceita(item.movimentacaoId()));
        HBox acao = new HBox(estornar);
        acao.setPrefWidth(30);
        acao.setAlignment(Pos.CENTER_RIGHT);

        HBox linha = new HBox(8, nome, qt, custo, acao);
        linha.getStyleClass().add("tabela-linha");
        linha.setPadding(new Insets(8, 4, 8, 4));
        linha.setAlignment(Pos.CENTER_LEFT);
        return linha;
    }

    // ------------------------------------------------------------ ações

    /**
     * Roteia o botão principal: adiciona à receita, ou faz a retirada avulsa.
     */
    private void acaoConfirmar() {
        if (receitaAberta != null) {
            adicionarAReceita();
        } else {
            confirmarRetirada();
        }
    }

    /**
     * Inicia uma receita com o nome digitado na barra.
     */
    private void iniciarReceita() {
        try {
            servicoReceitas.iniciar(campoNomeReceita.getText());
            campoNomeReceita.clear();
            campoPorcoes.setText("1");
            campoPrecoVenda.clear();
            atualizar();
        } catch (CardapioException e) {
            Dialogos.erro(e.getMessage());
        }
    }

    /**
     * Pesa o insumo selecionado e o adiciona à receita aberta.
     */
    private void adicionarAReceita() {
        Ingrediente i = seletor.getValue();
        BigDecimal peso = quantidadeDoInsumo(i);
        if (receitaAberta == null || i == null || peso == null) {
            return;
        }
        try {
            servicoReceitas.adicionarItem(receitaAberta.getId(), i.getId(), peso);
            campoPeso.clear();
            atualizar();
            aoMudarEstoque.run();
        } catch (CardapioException e) {
            Dialogos.erro(e.getMessage());
        }
    }

    /**
     * Desfaz a pesagem de um ingrediente, devolvendo-o ao estoque.
     *
     * @param movimentacaoId a linha a estornar
     */
    private void estornarItemReceita(int movimentacaoId) {
        if (receitaAberta == null) {
            return;
        }
        try {
            servicoReceitas.estornarItem(receitaAberta.getId(), movimentacaoId);
            atualizar();
            aoMudarEstoque.run();
        } catch (CardapioException e) {
            Dialogos.erro(e.getMessage());
        }
    }

    /**
     * Finaliza a receita aberta com as porções e o preço informados na barra.
     */
    private void finalizarReceita() {
        if (receitaAberta == null) {
            return;
        }
        try {
            Integer porcoes;
            try {
                porcoes = campoPorcoes.getText().isBlank()
                        ? null : Integer.parseInt(campoPorcoes.getText().trim());
            } catch (NumberFormatException e) {
                throw new CardapioException("As porções precisam ser um número inteiro.");
            }
            BigDecimal preco = null;
            if (!campoPrecoVenda.getText().isBlank()) {
                try {
                    preco = Formatos.lerNumero(campoPrecoVenda.getText());
                } catch (NumberFormatException e) {
                    throw new CardapioException("O preço de venda não é um número válido.");
                }
            }
            String nome = receitaAberta.getNome();
            servicoReceitas.finalizar(receitaAberta, porcoes, preco);
            atualizar();
            aoMudarEstoque.run();
            Dialogos.sucesso("Receita \"" + nome + "\" finalizada. "
                    + "O CMV e o histórico ficam no menu Receitas.");
        } catch (CardapioException e) {
            Dialogos.erro(e.getMessage());
        }
    }

    /**
     * Cancela a receita aberta e devolve os ingredientes ao estoque.
     */
    private void cancelarReceita() {
        if (receitaAberta == null) {
            return;
        }
        try {
            servicoReceitas.cancelar(receitaAberta.getId());
            atualizar();
            aoMudarEstoque.run();
        } catch (CardapioException e) {
            Dialogos.erro(e.getMessage());
        }
    }

    /**
     * Recalcula o visor, o botão e — no modo avulso — a tabela de custo.
     *
     * <p>O peso aparece no visor mesmo sem um ingrediente selecionado, para que a
     * balança já mostre a leitura assim que o operador abre a tela.</p>
     */
    private void recalcular() {
        Ingrediente i = seletor.getValue();
        BigDecimal peso = quantidadeDoInsumo(i);

        unidadeLabel.setText(i == null ? "kg" : i.getUnidade().getSigla());
        pesoGrande.setText(peso != null && peso.signum() > 0 ? Formatos.quantidade(peso) : "0,000");

        boolean temReceita = receitaAberta != null;
        confirmar.setText(temReceita ? "Adicionar à receita" : "Confirmar retirada");
        boolean temPeso = peso != null && peso.signum() > 0;
        boolean cabe = i != null && temPeso && i.getQtd().subtract(peso).signum() >= 0;
        confirmar.setDisable(!cabe);

        if (!temReceita) {
            renderTabelaAvulsa(i, peso);
        }
    }

    /**
     * Desenha a tabela de custo da retirada avulsa (quando não há receita).
     *
     * @param i    o insumo selecionado, ou {@code null}
     * @param peso o peso atual, ou {@code null}
     */
    private void renderTabelaAvulsa(Ingrediente i, BigDecimal peso) {
        tituloPainelDir.setText("Tabela de Custo da Porção");
        tabelaCusto.getChildren().clear();

        if (i == null) {
            tabelaCusto.getChildren().add(vazio("Selecione um ingrediente para calcular o custo"));
            return;
        }
        if (peso == null || peso.signum() <= 0) {
            tabelaCusto.getChildren().add(vazio("Informe o peso para calcular o custo"));
            return;
        }

        BigDecimal custo = i.getPreco().multiply(peso).setScale(2, RoundingMode.HALF_UP);
        BigDecimal restante = i.getQtd().subtract(peso);

        tabelaCusto.getChildren().addAll(
                cabecalhoTabela(),
                linhaTabela("Preço de referência",
                        Formatos.dinheiro(i.getPreco()) + " / " + i.getUnidade().getSigla(), ""),
                linhaTabela("Peso da porção",
                        Formatos.quantidadeComUnidade(peso, i.getUnidade().getSigla()),
                        Formatos.dinheiro(custo)),
                linhaTabela("Estoque antes",
                        Formatos.quantidadeComUnidade(i.getQtd(), i.getUnidade().getSigla()),
                        Formatos.dinheiro(i.getValorEmEstoque())),
                linhaTabela("Estoque depois",
                        Formatos.quantidadeComUnidade(restante, i.getUnidade().getSigla()),
                        Formatos.dinheiro(i.getPreco().multiply(restante)
                                .setScale(2, RoundingMode.HALF_UP))));

        if (restante.signum() < 0) {
            Label aviso = new Label("O peso informado é maior do que o estoque disponível.");
            aviso.getStyleClass().add("mensagem-erro");
            aviso.setWrapText(true);
            tabelaCusto.getChildren().add(aviso);
        }
    }

    /**
     * Grava a retirada avulsa correspondente ao peso informado.
     */
    private void confirmarRetirada() {
        Ingrediente i = seletor.getValue();
        BigDecimal peso = quantidadeDoInsumo(i);
        if (i == null || peso == null) {
            return;
        }
        try {
            BigDecimal novoSaldo = servico.registrarSaida(i.getId(), peso,
                    "Pesagem confirmada na balança");
            campoPeso.clear();
            atualizar();
            aoMudarEstoque.run();
            Dialogos.sucesso("Retirada registrada. O estoque de " + i.getNome()
                    + " passou a ser " + Formatos.quantidadeComUnidade(
                            novoSaldo, i.getUnidade().getSigla()) + ".");
        } catch (EstoqueException e) {
            Dialogos.erro(e.getMessage());
        }
    }

    /**
     * Pede a tara ao ESP32 e limpa o peso digitado.
     */
    private void tarar() {
        campoPeso.clear();
        usandoSensor = true;
        if (balanca.solicitarTara()) {
            definirStatus("Tara solicitada — aguardando o sensor zerar", true);
        } else {
            definirStatus("Não foi possível pedir a tara ao servidor", false);
        }
    }

    /**
     * Devolve a quantidade a usar, já na unidade do insumo.
     *
     * <p>Um valor digitado é tratado como já estando na unidade do insumo. Sem
     * nada digitado, usa a leitura da balança (em kg) e a converte: gramas e
     * mililitros recebem o fator 1000, e o líquido é pesado como se 1 kg valesse
     * 1 L — a regra de negócio adotada, já que a balança pesa tudo, inclusive
     * líquido. Sem insumo selecionado, devolve a leitura crua em kg para o visor.</p>
     *
     * @param i o insumo selecionado, ou {@code null}
     * @return a quantidade na unidade do insumo, ou {@code null}
     */
    private BigDecimal quantidadeDoInsumo(Ingrediente i) {
        String texto = campoPeso.getText();
        if (texto != null && !texto.isBlank()) {
            try {
                return new BigDecimal(texto.trim().replace(",", "."));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        BigDecimal kg = pesoDoSensor;
        if (kg == null || i == null) {
            return kg;
        }
        return switch (i.getUnidade()) {
            case G, ML -> kg.multiply(MIL);
            default -> kg;
        };
    }

    /**
     * Lê as porções digitadas na barra da receita.
     *
     * @return o número de porções, ou {@code null} se vazio/invalido
     */
    private Integer lerPorcoes() {
        try {
            return campoPorcoes.getText().isBlank()
                    ? null : Integer.parseInt(campoPorcoes.getText().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Lê o preço de venda digitado na barra da receita.
     *
     * @return o preço, ou {@code null} se vazio/invalido
     */
    private BigDecimal lerPreco() {
        String t = campoPrecoVenda.getText();
        if (t == null || t.isBlank()) {
            return null;
        }
        try {
            return Formatos.lerNumero(t);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Monta a linha de cabeçalho da tabela de custo avulsa.
     *
     * @return a linha de cabeçalho
     */
    private HBox cabecalhoTabela() {
        return linhaBase("Grandeza", "Quantidade", "Valor (R$)", "tabela-cabecalho");
    }

    /**
     * Monta uma linha de dados da tabela de custo avulsa.
     *
     * @param grandeza   a descrição
     * @param quantidade o valor do meio
     * @param valor      o valor monetário
     * @return a linha montada
     */
    private HBox linhaTabela(String grandeza, String quantidade, String valor) {
        return linhaBase(grandeza, quantidade, valor, "tabela-linha");
    }

    /**
     * Monta uma linha da tabela com três colunas.
     *
     * @param a      primeira coluna
     * @param b      segunda coluna
     * @param c      terceira coluna
     * @param estilo a classe de estilo
     * @return a linha montada
     */
    private HBox linhaBase(String a, String b, String c, String estilo) {
        Label l1 = new Label(a);
        Label l2 = new Label(b);
        Label l3 = new Label(c);
        l1.setPrefWidth(180);
        l2.setPrefWidth(150);
        HBox.setHgrow(l3, Priority.ALWAYS);
        l3.setMaxWidth(Double.MAX_VALUE);
        l3.setAlignment(Pos.CENTER_RIGHT);

        HBox linha = new HBox(8, l1, l2, l3);
        linha.getStyleClass().add(estilo);
        linha.setPadding(new Insets(9, 4, 9, 4));
        return linha;
    }

    /**
     * Monta a mensagem exibida quando não há o que mostrar.
     *
     * @param texto a mensagem
     * @return o rótulo montado
     */
    private Label vazio(String texto) {
        Label l = new Label(texto);
        l.getStyleClass().add("pagina-sub");
        l.setPadding(new Insets(24, 0, 24, 0));
        l.setMaxWidth(Double.MAX_VALUE);
        l.setAlignment(Pos.CENTER);
        return l;
    }

    /**
     * Envolve um campo com o seu rótulo.
     *
     * @param texto o rótulo
     * @param campo o controle
     * @return a caixa com rótulo e campo
     */
    private VBox rotulado(String texto, Region campo) {
        Label rotulo = new Label(texto);
        rotulo.getStyleClass().add("rotulo-campo");
        campo.setMaxWidth(Double.MAX_VALUE);
        return new VBox(4, rotulo, campo);
    }
}
