# TapFlow 1.3.0 — lista de testes no aparelho

Aparelho: Samsung SM-S916B (Android 17). App instalado como **TapFlow** (`br.com.tapflow`).
Marque cada item; os que falharem viram bug com o número do item.

## 0. Preparação (uma vez)

1. Abrir o app → tocar **Ativar acessibilidade** → em Configurações → Acessibilidade → **Apps instalados** → **TapFlow** → ligar. Voltar ao app.
2. Se aparecer **Permitir sobrepor outros apps**, permitir (só é necessário se o painel não aparecer).
3. Aceitar a permissão de **notificações**.
4. Em Ajustes (⚙) → **Bateria: sem restrições** → escolher "Sem restrições" para o TapFlow.

## 1. Permissões e estado

1. Com a acessibilidade ligada, a tela inicial **não** mostra o cartão "Falta ativar a acessibilidade".
2. Em Ajustes, "Serviço de acessibilidade" e "Sobrepor outros apps" aparecem com **✓ ativo**.
3. Desligar a acessibilidade nas configurações e voltar ao app → o cartão de aviso reaparece; tocar em **▶** de um script mostra o aviso "Ative a acessibilidade primeiro" (não trava).

## 2. Painel flutuante

4. Ao ativar a acessibilidade, a **pílula** aparece sobre a tela (fora do app também).
5. Arrastar a pílula para outra posição → ela acompanha o dedo e **lembra a posição** depois de fechar/abrir o app.
6. Parar de mexer por ~5 s → a pílula **colapsa em bolha**; tocar na bolha **expande** de novo.
7. Segurar a pílula (long press) → abre o menu (Abrir TapFlow / Esconder painel / Mostrar-ocultar cliques / Velocidade / Fechar).
8. "Esconder painel" faz a pílula sumir; em Ajustes → "Mostrar painel" ela volta.
9. Em Ajustes, mudar **Tamanho do painel** e **Recolher após** → o painel reabre com o novo tamanho.

## 3. Gravação (núcleo)

10. **● Gravar novo** → o app vai para segundo plano e aparece a barra vermelha no topo com **3-2-1**.
11. Após a contagem, abrir qualquer app (ex.: Calculadora ou Configurações) e tocar em 3 lugares diferentes, com ~1 s entre eles.
12. Durante a gravação, os toques **funcionam no app de baixo** (a calculadora realmente registra os dígitos) e o contador na barra sobe (1, 2, 3).
13. Tocar em **Parar** → volta uma mensagem "3 passos salvos" e o script aparece na lista com nome "Gravação dd/MM hh:mm".
14. O resumo do item mostra a quantidade de passos e a duração estimada coerente com o que você fez (ex.: ~3 s).
15. Repetir a gravação fazendo um **swipe** (arrastar o dedo) → o passo é salvo como "Deslizar" e reproduz o mesmo movimento.
16. Repetir a gravação segurando o dedo por ~1 s → o passo é salvo como "Toque longo".

## 4. Reprodução

17. Tocar **▶** no script gravado → o app vai para segundo plano e os toques são repetidos nos mesmos lugares, com o mesmo ritmo.
18. O **loop** acontece: ao terminar, recomeça depois do intervalo (padrão 1 s) — pare com ⏹ no painel.
19. **⏹** no painel para a execução imediatamente e a notificação some.
20. **⏸** pausa (os pinos param de avançar) e **▶** retoma do mesmo passo.
21. Tocar na tela do aparelho durante a execução cancela o gesto em curso (comportamento esperado do Android) e a execução segue para o próximo passo.

## 5. Mostrar/ocultar cliques (pinos)

22. Ao iniciar a execução, os **pinos numerados** aparecem nos pontos do script, sobre o app de baixo.
23. O pino do passo atual fica **maior** que os outros.
24. O botão **olho** no painel alterna mostrar/ocultar os pinos na hora, sem parar a execução.
25. Em Ajustes, mudar **Opacidade dos pinos** para 30% → os pinos ficam visivelmente mais transparentes.
26. Desligar "Mostrar os cliques na tela" → os pinos não aparecem mais ao rodar.

## 6. Edição

27. Tocar no item do script (não no ▶) → abre o **editor** com a lista de passos numerados.
28. Tocar em um passo → abre o diálogo com: tipo (Toque/Longo/Deslizar/Espera), mini-mapa, atraso antes e duração.
29. Mudar o **atraso antes** de um passo de 300 para 2000 ms → salvar → o resumo do cabeçalho mostra duração maior e a execução respeita a nova espera.
30. No mini-mapa, **arrastar o pino** → salvar → rodar → o toque acontece na nova posição.
31. Arrastar pelo **≡** → reordenar dois passos → soltar → rodar → a ordem executada é a nova.
32. **⋮** de um passo → Duplicar → o passo aparece duas vezes; Excluir → some.
33. **⋮** do passo → **Repetir com deslocamento** (3 cópias, X=10%) → surgem 3 cópias deslocadas para a direita; rodar e conferir que os toques andam em linha.
34. **＋ Passo** → "Toque no centro" → o passo entra no fim e o diálogo abre para ajuste.
35. **＋ Passo** → "Deslizar 2 dedos" → rodar em um app que aceite pinça (ex.: Fotos) e verificar se o gesto de dois dedos é aceito (pode falhar em alguns apps — anotar qual).
36. **● Gravar mais** dentro do editor → gravar 2 toques → eles são **adicionados ao fim** do script existente.
37. Tocar no nome do script no cabeçalho → renomear → o novo nome aparece no editor e na lista.

## 7. Configuração de execução

38. **⋮ → Configurar execução** → mudar **Intervalo entre ciclos** para 3000 ms → no loop, a pausa entre ciclos fica de 3 s.
39. Mudar **Repetições** para 2 → ao rodar, executa 2 ciclos e para sozinho (mensagem "Fim: …").
40. Mudar **Repetições** para 0 → roda infinito até ⏹.
41. **App alvo** → escolher um app instalado → ao rodar o script, esse app é aberto automaticamente antes dos toques.
42. Variação de tempo 20% e posição 10 px → os toques ficam levemente diferentes a cada ciclo (visível nos pinos/timing).
43. Ajustes → **Velocidade 150%** → a execução fica visivelmente mais rápida.

## 8. Ajustes e notificação

44. Ajustes → **Modo silencioso** ligado → as mensagens flutuantes (toasts) do app não aparecem mais.
45. Desligar **Mostrar notificação durante execução** → rodar um script → não aparece notificação.
46. Com notificação ligada, durante a execução os botões **Pausar / Cliques / Parar** na notificação funcionam.
47. Ajustes → **Bateria: sem restrições** abre a tela de otimização do sistema.

## 9. Scripts: atalhos, importar/exportar

48. Na tela inicial, **⤓** (importar) aceita um arquivo `.json` exportado antes e cria o script na lista.
49. **⋮ → Compartilhar** abre o seletor do Android com o JSON do script no texto.
50. Editor → **⋮ → Exportar arquivo** salva um `.json` no local escolhido; importar esse arquivo na tela inicial recria o script.
51. Editor → **⋮ → Duplicar** cria uma cópia "(cópia)" na lista.
52. Editor → **⋮ → Excluir** remove o script (com confirmação) e volta para a lista.
53. Na tela inicial, **⋮ → Excluir** também remove com confirmação.
54. Segurar o ícone do TapFlow na tela inicial → aparecem os atalhos **Gravar** e até 4 scripts → tocar em um script executa direto, sem abrir o app.

## 10. Gatilho (P2)

55. Editor → **⋮ → Configurar execução → Gatilho → Texto de botão** → digitar um texto que existe em um app (ex.: "OK") → salvar. O cabeçalho mostra "· gatilho texto".
56. Abrir o app que tem esse botão → quando o texto aparece, o script roda sozinho (aparece o aviso "Gatilho …").
57. Gatilho com **"Rodar uma vez só"** marcado → roda apenas na primeira vez; depois não dispara mais até editar o gatilho.
58. Gatilho por **ID de view** (`com.app:id/botao`) → dispara quando a view com esse ID aparece.
59. Gatilho por **Texto de notificação** → dispara quando chega uma notificação contendo a palavra.
60. **Restringir a um app** (pacote preenchido) → o gatilho ignora outros apps.

## 11. Agendamento (P2)

61. Editor → **⋮ → Configurar execução → Agendar diariamente** → escolher um horário 2–3 minutos à frente → salvar. O cabeçalho mostra "· HH:MM".
62. Deixar o aparelho com a tela bloqueada/parado nesse horário → o script executa (com a acessibilidade ativa) e reagenda para o dia seguinte.
63. **Desativar** o agendamento → nada executa no horário.
64. Reiniciar o aparelho → o agendamento continua ativo (reagendado pelo boot).

## 12. Robustez

65. Com o app fechado (removido dos recentes) mas acessibilidade ligada, a pílula continua aparecendo e o ▶ funciona.
66. Rodar um script de 20+ passos → o painel e os pinos não travam a tela (sem queda de FPS perceptível).
67. Girar a tela no meio de uma execução → a execução continua (os pinos podem ficar na posição antiga — anotar).
68. Abrir um app com proteção de tela (banco) com os pinos ligados → anotar se a sobreposição aparece ou não.
69. Rodar por 10 minutos em loop → o aparelho não aquece de forma anormal e o app não é morto pelo sistema.
70. Verificar em Ajustes do Android → Bateria → uso: o TapFlow não deve aparecer como grande consumidor quando parado.

---

## 13. Gravação: pass-through e fila (regressão da 1.1.0 / 1.1.1)

71. Gravar **um único toque** na calculadora → a calculadora registra o dígito **e** o contador sobe para 1 (o bug antigo travava a captura no primeiro toque).
72. Gravar **10 toques rápidos** seguidos → contador = 10 e o app de baixo recebe os 10.
73. Gravar um **swipe curvo** (arrastar em “S”) → abrir o editor e conferir que o caminho salvo é a curva (não uma reta).
74. Durante a gravação, tocar em **Pausar** → tocar 2 vezes (nada deve ser gravado) → **Continuar** → tocar 1 vez → contador = 1.
75. Começar a gravar, trocar de app no meio e continuar tocando → todos os toques entram no mesmo script.

## 14. Gravação sem overlay (por eventos)

76. Ajustes → **Gravar sem overlay (por eventos)** → gravar 3 toques em botões da calculadora → 3 passos salvos.
77. No mesmo modo, tocar no meio de uma tela sem views clicáveis (ex.: área vazia/jogo) → nada é gravado (esperado); o log mostra a gravação ativa.
78. Voltar o ajuste para o modo overlay e repetir o teste 71.

## 15. Perfil por app (rodar ao abrir)

79. Editor → **Configurar execução** → escolher **App alvo** + marcar **Rodar sozinho ao abrir o app alvo** → sair e abrir o app alvo → o script roda sozinho.
80. O mesmo script **sem** app alvo definido (ou caixa desmarcada) → não roda ao trocar de app.
81. Com um script rodando, abrir outro app → nenhum outro script é disparado no meio.

## 16. Backup e desfazer

82. Ajustes → Diagnóstico → **Exportar backup (.zip)** → escolher um local → excluir um script → tela inicial **⤓** → escolher o `.zip` → o script volta (mensagem “Backup restaurado: N script(s)”).
83. Editor → excluir um passo → **⋮ → ↶ Desfazer** → o passo volta; **⋮ → ↷ Refazer** → some de novo.
84. Fazer 3 alterações e desfazer 3 vezes → o estado volta ao inicial (limite de 20 níveis).

## 17. Diagnóstico e robustez

85. Ajustes → Diagnóstico mostra: **Serviço ✓**, tela em px, “Gestos: N · último ok/falhou em X ms”.
86. **Testar toque no centro** → aviso “Toque enviado” e o toque acontece no centro da tela.
87. Girar a tela para paisagem e rodar um script → os toques caem nos lugares certos (tamanho recalculado).
88. Desligar a acessibilidade no meio de uma gravação → nenhum script parcial é salvo; o log registra “gravação cancelada sem salvar”.
89. Fechar o painel (✕) → reabrir o app → o painel **não** volta sozinho (só em Ajustes → Mostrar painel).
90. Corromper um arquivo em `files/scripts/*.json` (`adb shell run-as br.com.tapflow`), abrir o app → a lista abre normalmente, o script corrompido vira `.bad` e o log registra.

## 18. Gravação sem duplicar (regressão da 1.1.1)

91. Gravar **um único toque** no meio da tela → contador = 1 e o editor mostra **1 passo** (o bug da 1.1.0 gravava o eco do gesto reenviado: cada toque virava 2).
92. Gravar 1 toque + 1 swipe → contador = 2 e o editor mostra 2 passos, com as coordenadas dos pares **diferentes** entre si.
93. Gravar 5 toques em botões diferentes → contador = 5, o app de baixo recebe os 5 e nenhum passo aparece repetido.
94. Se aparecer duplicação, o log (`files/logs/tapflow.log`) mostra `eco do gesto reenviado descartado`; a segunda rede aparece como `toque repetido descartado` (dedupe de 120 ms / 3 px no `Recorder`).

## 19. Toque chegando no app de baixo + app vinculado (1.1.2)

95. **Regressão da 1.1.1:** gravar 3 toques na calculadora → os 3 dígitos aparecem **e** o contador mostra 3 (na 1.1.1 o contador ficava certo mas o app de baixo não recebia mais o toque).
96. Gravar 1 toque + 1 swipe no app de baixo → o app reage aos dois e o editor mostra 2 passos.
97. Gravar abrindo a **Calculadora**, depois abrir o **YouTube** e tocar → ao parar, o aviso mostra a quantidade de passos e o nome do app vinculado; o script na tela inicial mostra `· abre <app>`.
98. Com o app vinculado, tocar **▶** no script a partir da tela inicial → o TapFlow abre o app vinculado, espera ele aparecer e só então começa os passos (o log mostra `abrindo app alvo` e `app alvo na frente`).
99. Editor → **Configurar execução** → **App alvo** → escolher outro app → o botão passa a mostrar o **nome** do app (não o pacote) e o cabeçalho mostra `· abre <app>`; desmarcar para **Nenhum** mantém o script sem abrir app.
100. Rodar um script cujo app vinculado foi desinstalado → aviso `O app vinculado não está instalado` e os passos não são disparados no app errado.

## 20. Reenvio adaptativo (1.1.3)

101. **Regressão da 1.1.2:** gravar 3 toques em botões diferentes de outro app **sem pausar** → o app de baixo reage aos 3 e o contador mostra 3 (na 1.1.2 o contador ficava certo mas o app não recebia o toque; só funcionava pausado).
102. Gravar 1 tap + 1 swipe no app de baixo → o app reage aos dois, o editor mostra 2 passos e nenhum passo duplicado.
103. Se o app de baixo ainda não receber algum toque, o log mostra `eco do gesto reenviado descartado (camada ainda tocável)` seguido de `gesto voltou para a camada · reenviando (2ª tentativa)`; se chegar em 4 tentativas, o log mostra `não chegou no app` — relatá-lo, porque significa que o sistema demorou mais que ~800 ms para aplicar o flag.
104. Durante a gravação normal, o app de baixo responde com atraso pequeno (dezenas de ms); toques muito rápidos (mais de ~5 por segundo) podem não ser gravados, porque a camada fica sem toque enquanto o gesto é injetado.

## 21. Sincronização online (1.2.0+)

105. Abrir **Sincronização online** → informar URL do servidor → criar conta com email e senha (≥6) → mensagem "Conta criada" e status "Conectado".
106. Fazer login com conta existente → status "Conectado como <email>".
107. Com pelo menos 1 script local, tocar **Sincronizar agora** → status "Sync OK: N enviados, M recebidos" e toast com contadores.
108. Abrir o mesmo app em outro aparelho (ou limpar dados e relogar) → sincronizar → os scripts aparecem.
109. Editar um script em um aparelho, sincronizar nos dois → a versão mais recente (updatedAt) vence.
110. Tocar **Sair da conta** → status "Desconectado"; sincronizar sem login mostra "Configure servidor e faça login primeiro".

## 22. Reordenação manual de scripts (1.2.1+)

111. Na lista, usar os botões Subir/Descer (ou arrastar) em um script → a ordem muda e persiste após fechar/abrir o app.
112. Mover um script para o topo e para o final → aparece nas extremidades da lista.
113. Rodar após reordenar → a execução segue a nova ordem? (reordenação afeta apenas a lista; a execução segue o script selecionado).

## 23. Painel X para execução (1.3.0)

114. Com o painel aberto, tocar no **X** → inicia a execução do script selecionado **e** fecha o painel.
115. Após fechar pelo X, o painel pode ser reaberto em Ajustes → Mostrar painel.

## 24. Barra de gravação móvel e Desfazer (1.3.0)

116. Durante a gravação, a barra vermelha pode ser **arrastada** para outra posição e permanece lá.
117. Tocar **Desfazer** durante a gravação → o último passo gravado é removido e o contador diminui.
118. Desfazer até zerar passos → o script fica vazio (ou não é salvo ao parar, conforme implementação).

## 25. Aninhamento de scripts — passo "Executar script" (1.3.0)

119. No editor, **＋ Passo → Executar script** → escolher um script existente e repetições (repeat) → o passo entra na lista.
120. Rodar o script pai → os passos do script filho são executados na sequência, repeat vezes.
121. Aninhar um script em si mesmo (ou cadeia >5 níveis) → não trava; o log mostra "aninhamento maximo atingido" e a execução para o ramo.
122. Script filho inexistente ou vazio → toast "Script aninhado nao encontrado" e a execução segue.

## 26. App alvo sem reabrir seleção (1.3.0)

123. Editor → **Configurar execução → App alvo** → escolher um app → o botão passa a mostrar o **nome** do app e o cabeçalho mostra `· abre <app>` sem reabrir o diálogo.
124. Desmarcar para **Nenhum** → o script fica sem abrir app e o cabeçalho perde `· abre`.

## Como reportar um problema

Informe: número do teste, o que esperava, o que aconteceu, o script usado (nome) e, se possível, o log:

```bash
adb logcat -d | grep -i tapflow > tapflow-log.txt
```
