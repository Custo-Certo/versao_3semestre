@echo off
rem ===================================================================
rem  Custo Certo - abre o sistema completo
rem
rem  Faz tudo em um passo: liga o MySQL se ele nao estiver no ar,
rem  espera o banco responder e abre a aplicacao JavaFX.
rem
rem  Basta dar duplo clique neste arquivo.
rem
rem  Para ligar o MySQL sozinho, o script usa o arquivo indicado na variavel
rem  CUSTOCERTO_MYSQL ou, sem ela, MySQL\iniciar-mysql.bat na pasta do usuario.
rem  Se nao achar nenhum, avisa e abre o sistema mesmo assim.
rem ===================================================================
title Custo Certo - inicializacao
cd /d "%~dp0"

echo.
echo   CUSTO CERTO - Projeto Integrador FATEC Indaiatuba
echo   -------------------------------------------------
echo.

rem ----- 1. O MySQL ja esta rodando? -----
netstat -an | findstr /c:":3306" | findstr /c:"LISTENING" >nul
if not errorlevel 1 goto banco_pronto

rem ----- O banco fica em outra maquina? Entao nao ha o que ligar aqui -----
if not exist config.properties goto banco_local
findstr /b /c:"db.host=localhost" /c:"db.host=127.0.0.1" config.properties >nul
if errorlevel 1 goto banco_remoto

:banco_local
if not defined CUSTOCERTO_MYSQL set "CUSTOCERTO_MYSQL=%USERPROFILE%\MySQL\iniciar-mysql.bat"
if not exist "%CUSTOCERTO_MYSQL%" goto banco_ausente
echo   [1/2] Iniciando o servidor MySQL...
start "Custo Certo - MySQL (NAO FECHE esta janela)" "%CUSTOCERTO_MYSQL%"

:esperar
timeout /t 1 /nobreak >nul
netstat -an | findstr /c:":3306" | findstr /c:"LISTENING" >nul
if errorlevel 1 goto esperar
goto banco_ok

:banco_remoto
echo   [1/2] Banco em outra maquina da rede, conforme o config.properties.
goto abrir

:banco_ausente
echo   [1/2] AVISO: o MySQL esta desligado e nao achei como liga-lo.
echo         Ligue o MySQL desta maquina antes de entrar no sistema.
goto abrir

:banco_pronto
echo   [1/2] MySQL ja estava rodando.
goto abrir

:banco_ok
echo         MySQL respondendo na porta 3306.

:abrir
echo   [2/2] Abrindo a aplicacao...
echo.
echo   Contas para entrar:
echo     admin@custocerto.com.br    / admin123      (Administrador)
echo     denilson@letscoffee.com.br / gestor123     (Gestor)
echo     marina@letscoffee.com.br   / operador123   (Operador)
echo.

call mvnw.cmd -q javafx:run

echo.
echo   Aplicacao encerrada.
echo   Se o MySQL abriu em outra janela, feche-a para desligar o banco.
echo.
pause
