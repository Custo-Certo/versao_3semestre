-- =====================================================================
-- Custo Certo - Carga das execucoes de receita
-- Projeto Integrador - FATEC Indaiatuba
--
-- Executar por ultimo, DEPOIS de 01, 02, 03_schema_receitas_vendas e
-- 03_schema_receitas, em um banco NOVO. Garante o minimo de 5 linhas em
-- execucoes_receita e liga as saidas de estoque da carga inicial as
-- receitas que as geraram, com o preco do insumo na epoca.
-- A condicao EXISTS evita ligar saidas a outra receita se o banco ja
-- estiver em uso. Pode ser executado mais de uma vez.
-- =====================================================================

USE custo_certo;

INSERT IGNORE INTO execucoes_receita
    (id, nome, status, porcoes, preco_venda, observacao, inicio, fim) VALUES
    (1, 'Espresso - produção de julho',      'finalizada', 100,  9.00, '18 g de café por dose',          '2026-07-20 07:30:00', '2026-07-20 18:00:00'),
    (2, 'Leite vaporizado - julho',          'finalizada',  20, 12.00, '125 ml por porção',              '2026-07-22 07:30:00', '2026-07-22 18:00:00'),
    (3, 'Bolos da confeitaria - agosto',     'finalizada',  40, 15.00, 'Açúcar das massas do mês',       '2026-08-12 06:00:00', '2026-08-12 11:00:00'),
    (4, 'Chocolate quente - agosto',         'finalizada',  60, 14.00, '25 g de chocolate por porção',   '2026-08-25 07:30:00', '2026-08-25 18:00:00'),
    (5, 'Mocha - teste de receita',          'cancelada',  NULL, NULL, 'Cancelada antes da pesagem',     '2026-08-26 09:00:00', '2026-08-26 09:05:00');

UPDATE movimentacoes_estoque SET execucao_id = 1, preco_unitario = 49.90
 WHERE id = 4 AND tipo = 'saida' AND execucao_id IS NULL
   AND EXISTS (SELECT 1 FROM execucoes_receita WHERE id = 1 AND nome = 'Espresso - produção de julho');

UPDATE movimentacoes_estoque SET execucao_id = 2, preco_unitario = 5.40
 WHERE id = 5 AND tipo = 'saida' AND execucao_id IS NULL
   AND EXISTS (SELECT 1 FROM execucoes_receita WHERE id = 2 AND nome = 'Leite vaporizado - julho');

UPDATE movimentacoes_estoque SET execucao_id = 3, preco_unitario = 4.75
 WHERE id = 8 AND tipo = 'saida' AND execucao_id IS NULL
   AND EXISTS (SELECT 1 FROM execucoes_receita WHERE id = 3 AND nome = 'Bolos da confeitaria - agosto');

UPDATE movimentacoes_estoque SET execucao_id = 4, preco_unitario = 28.40
 WHERE id = 10 AND tipo = 'saida' AND execucao_id IS NULL
   AND EXISTS (SELECT 1 FROM execucoes_receita WHERE id = 4 AND nome = 'Chocolate quente - agosto');
