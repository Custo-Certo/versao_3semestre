package br.com.custocerto.service;

import br.com.custocerto.util.ConfiguracaoBanco;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lê o peso da balança por meio do servidor Java da rede local.
 *
 * <p>O ESP32 <b>envia</b> cada leitura ao servidor ({@code POST /balanca/peso}),
 * cerca de dez vezes por segundo. Esta classe é o cliente que consulta a última
 * leitura ({@code GET /balanca/peso}) e pede a tara ({@code POST /balanca/tara}),
 * no endereço configurado em {@code balanca.url}. O aplicativo não conversa
 * diretamente com a balança.</p>
 *
 * <p>As máquinas do grupo não têm privilégio de administrador, e abrir porta de
 * <em>entrada</em> no Firewall do Windows travou o acesso pela rede. Com este
 * desenho, a estação e a balança fazem apenas conexões de <em>saída</em>: só a
 * máquina servidora recebe conexões.</p>
 *
 * <p><b>Por que consulta repetida e não um fluxo aberto:</b> perguntar a cada
 * {@value #INTERVALO_MS} ms em rede local é simples, retoma sozinho depois de uma
 * queda e custa pouco, porque a resposta tem poucas dezenas de bytes.</p>
 *
 * <p>Esta é a única parte do sistema que fala HTTP. Todo o acesso a dados
 * continua sendo feito pelo próprio Java via JDBC, conforme a decisão D1-A: o
 * que vem por aqui é a leitura instantânea de um sensor, que não existe no
 * banco.</p>
 *
 * @author Equipe Custo Certo - FATEC Indaiatuba
 * @version 2.0
 */
public class BalancaClient {

    /** Intervalo entre consultas ao servidor, em milissegundos. */
    private static final int INTERVALO_MS = 400;

    /** Extrai o peso do corpo JSON sem precisar de biblioteca externa. */
    private static final Pattern PESO =
            Pattern.compile("\"peso\"\\s*:\\s*(-?[0-9]+(?:\\.[0-9]+)?)");

    /**
     * Espera antes de voltar a consultar quando o servidor não responde.
     *
     * <p>Mais longa que o intervalo normal de propósito: se o servidor está
     * fora do ar, insistir a cada instante só gasta rede.</p>
     */
    private static final int ESPERA_APOS_FALHA_MS = 2000;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .build();

    private volatile boolean ativo;
    private Thread thread;

    /**
     * Começa a consultar a balança e a entregar cada leitura.
     *
     * <p>A consulta roda em uma thread própria, marcada como <em>daemon</em>
     * para não impedir o encerramento da aplicação. Se o servidor parar de
     * responder, a thread continua tentando, e a leitura volta sem precisar
     * reabrir a tela.</p>
     *
     * @param aoReceber     chamado a cada leitura bem-sucedida
     * @param aoMudarEstado chamado quando o servidor some ou volta a responder
     */
    public void conectar(Consumer<Leitura> aoReceber, Consumer<Boolean> aoMudarEstado) {
        if (ativo) {
            return;
        }
        ativo = true;

        thread = new Thread(() -> {
            boolean respondiaAntes = false;

            while (ativo) {
                java.math.BigDecimal peso = consultarPeso();
                boolean respondeAgora = peso != null;

                // Só avisa a tela quando o estado muda de verdade. Repetir o
                // aviso a cada leitura faria a interface se redesenhar à toa.
                if (respondeAgora != respondiaAntes) {
                    aoMudarEstado.accept(respondeAgora);
                    respondiaAntes = respondeAgora;
                }

                if (respondeAgora) {
                    aoReceber.accept(new Leitura(peso, true));
                }

                try {
                    Thread.sleep(respondeAgora ? INTERVALO_MS : ESPERA_APOS_FALHA_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }, "balanca-consulta");

        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Pergunta ao servidor o último peso enviado pela balança.
     *
     * @return o peso lido, ou {@code null} se o servidor não respondeu
     */
    private java.math.BigDecimal consultarPeso() {
        try {
            HttpRequest requisicao = HttpRequest.newBuilder()
                    .uri(URI.create(ConfiguracaoBanco.getUrlBalanca() + "/peso"))
                    .header("Accept", "application/json")
                    .timeout(Duration.ofSeconds(2))
                    .GET()
                    .build();

            HttpResponse<String> resposta =
                    http.send(requisicao, HttpResponse.BodyHandlers.ofString());

            if (resposta.statusCode() != 200) {
                return null;
            }

            Matcher peso = PESO.matcher(resposta.body());
            return peso.find() ? new java.math.BigDecimal(peso.group(1)) : null;

        } catch (IOException | RuntimeException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /**
     * Manda a balança zerar.
     *
     * <p>O pedido fica registrado no servidor, que o devolve ao ESP32 na resposta
     * da leitura seguinte: é nesse momento que a balança zera.</p>
     *
     * @return {@code true} se o servidor aceitou o pedido
     */
    public boolean solicitarTara() {
        try {
            HttpRequest requisicao = HttpRequest.newBuilder()
                    .uri(URI.create(ConfiguracaoBanco.getUrlBalanca() + "/tara"))
                    .header("Content-Type", "application/json")
                    .timeout(Duration.ofSeconds(3))
                    .POST(HttpRequest.BodyPublishers.ofString("{}"))
                    .build();

            return http.send(requisicao, HttpResponse.BodyHandlers.discarding())
                    .statusCode() < 400;
        } catch (IOException | RuntimeException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /**
     * Encerra a consulta à balança.
     */
    public void desconectar() {
        ativo = false;
        if (thread != null) {
            thread.interrupt();
        }
    }

    /**
     * Uma leitura instantânea da balança.
     *
     * @param peso   o peso lido, na unidade calibrada no firmware
     * @param online se o servidor respondeu a esta consulta
     */
    public record Leitura(java.math.BigDecimal peso, boolean online) {
    }
}
