# Escopo de dados como valor: acabar com a regra de negócio duplicada entre services e tools de IA

**Data:** 2026-09-01 · **Estado:** desenhado, não implementado · **Origem:** revisão de arquitetura do
módulo de IA (candidato A de cinco)

Este documento registra o entendimento fechado antes de escrever código. Ele descreve **o que foi
decidido e por quê**, incluindo as alternativas recusadas — não é um passo-a-passo de implementação.

---

## O defeito

Seis regras de negócio existem em duas cópias: uma no service que o painel usa, outra dentro de uma tool
de IA. Quando a cópia do service muda, a da IA continua respondendo o valor antigo — e é a IA que fala
com o gestor.

| Onde | Copia |
|---|---|
| `SaudeFinanceiraTool:75-100` | a aritmética de `FinancialEntryService.summary` |
| `Cliente360Tool:164-190` | a mesma aritmética, terceira cópia |
| `ResumoDoFunilTool:80-98` | o privado `DashboardService.buildQuotationStats` |
| `AvancarStatusSinistroTool:123-139` | `SinistroService.validateStatusTransition` |
| `RegistrarPagamentoTool:71-75` | a transição PENDENTE/VENCIDO→PAGO do `FinancialEntryService` |
| `ConverterCotacaoTool:79-85` | as recusas de `QuotationService.updateStatus` |

Duas delas admitem a cópia em comentário no próprio código.

### A causa

Não é desleixo do autor: é a **interface dos services**. Quinze métodos públicos de service recebem
`CustomUserDetails` — o principal autenticado do Spring — e **catorze deles usam esse parâmetro
exclusivamente para derivar escopo de dados**: ler o papel para decidir se filtram, e resolver o vendedor
a partir do usuário. A única exceção é `LeadService.updateStatus:203`, que propaga o `userId` para dentro
de um evento como autoria.

Uma tool de IA não tem principal HTTP. Ela roda numa thread de executor, com o escopo já congelado num
value object. Logo, ela **não consegue chamar o service** — e copia a regra.

O mesmo defeito produz um segundo sintoma: o lookup que resolve o vendedor do usuário logado está
copiado em **oito lugares**, sete deles com corpo literalmente idêntico.

---

## O movimento

Trocar `CustomUserDetails` por um value object de escopo na interface dos services de leitura. O tipo já
existe, bem desenhado, dentro do módulo de IA (`EffectiveScope`): quatro campos, deliberadamente sem
usuário e sem papel, porque a autorização já foi decidida antes. Ele sai do módulo de IA e vira
vocabulário do sistema.

A partir daí, controller, tool e job são três **adapters** sobre a mesma interface, e a regra existe uma vez.

---

## Decisões

**1. O recorte é leitura.** Só as três duplicatas de aritmética entram. As três de máquina de estados
ficam de fora porque exigem um movimento de design diferente: a tool DRAFT não quer *executar* a
transição, quer *perguntar se ela seria válida*, e hoje o service só oferece a regra acoplada à ação
(`updateStatus` valida e salva). Extrair a regra como predicado consultável é a mesma decisão que o
candidato D pede para o `ToolDraft` — os dois devem ser resolvidos juntos, depois.

**2. O value object é cego ao papel.** `DataScope` carrega operadora, unidade, natureza do escopo e
vendedor. Não carrega usuário nem papel. Se um service precisar do papel para algo que não seja escopo,
isso é autorização vazando para dentro do service, e o lugar de corrigir é o `@PreAuthorize` do
controller. Preservar essa pureza é o que dá ao tipo a chance de ser profundo.

**3. Quem resolve o escopo é um componente compartilhado, chamado explicitamente.** Um resolver, invocado
na primeira linha do handler, ao lado do `tenantAccessValidator` que já está lá. *Recusado:* um
`HandlerMethodArgumentResolver` do Spring — mais elegante e some com a repetição, mas esconde numa
anotação um passo que é fronteira de segurança, e a casa trata "todo handler valida, visivelmente" como
regra inviolável justamente por ser auditável por grep.

**4. O resolver valida e resolve na mesma chamada.** No `DashboardController:43-52` essas duas coisas já
são uma só: qual dos três validadores chamar *é* a escolha do escopo. Separá-las obrigaria o handler a
derivar o tipo de escopo só para escolher o validador, e derivar de novo dentro do resolver — a mesma
decisão tomada duas vezes, que é o padrão que este trabalho combate. Um resolver que devolvesse escopo
para uma unidade que o usuário não pode ver seria um footgun criado de propósito.

**5. O `tenantId` vem do path, legitimado pelo validador.** É o que já acontece. A regra "nunca confie no
`tenantId` do path" significa *nunca sem validar*, e a validação passa a ser garantida pelo resolver.
`PLATFORM_ADMIN` segue operando no tenant do path pelo early-return do validador.

**6. A costura do funil é um módulo novo, não um método público a mais.** `ResumoDoFunilTool` espelha um
método **privado**, e o público `getDashboard` devolve o `DashboardResponse` inteiro quando a tool quer
uma fatia. Extrai-se `QuotationFunnel` — uma interface de um método, escondendo a fan-out de escopo e as
três queries de agregação — chamado pelo dashboard e pela tool. *Recusado:* tornar o método privado
público, o que aumentaria a interface do `DashboardService`, exatamente o oposto do objetivo.

**7. A tool mantém o próprio record de resultado e projeta.** O que estava duplicado e machuca é a conta,
não o formato. O payload que vai ao modelo tem contrato próprio — teto de `maxResultChars`, nomes que o
LLM narra — e mandar o DTO de resposta HTTP direto ao modelo acoplaria o prompt à forma da API: qualquer
campo novo que o front pedisse passaria a vazar para o contexto sem ninguém decidir isso.
*Correção de rota:* a revisão inicial listava "3 DTOs duplicados somem" como ganho. Estava errado — ela
confundia duplicação de aritmética (o defeito) com duplicação de forma (legítima).

**8. O resolver devolve `DataScope`; o `AiScopeFactory` compõe por cima.** A fábrica da IA faz três
coisas, e só uma é compartilhável. As outras duas — recusar `PLATFORM_ADMIN` (regra de produto da IA v1)
e montar a identidade para auditoria — ficam no wrapper. *Recusado:* um resolver que devolvesse usuário e
papel juntos, porque devolveria ao service o acesso ao papel e deixaria a porta aberta para a autorização
reentrar por ali em seis meses.

**9. `EffectiveScope` é deletado.** Manter dois records de quatro campos idênticos recriaria, no nível do
tipo, a duplicação que este trabalho remove. As onze tools mudam import e tipo de parâmetro. O javadoc do
`EffectiveScope` — a melhor documentação de design do módulo — migra junto e passa a valer para o sistema.

**10. O conceito se chama funil de cotação.** O código tinha dois nomes para a mesma coisa:
`QuotationStats` no dashboard, `FunnelResult` na IA. "Estatísticas" descreve o formato; "funil" descreve o
conceito de negócio, e o módulo é nomeado pelo conceito. Registrado no `CONTEXT.md`. `QuotationStats`
sobrevive como DTO da resposta HTTP — vira a projeção do controller, conforme a decisão 7.

**11. Três PRs, e o motivo é revisão, não tamanho.** Se a troca de assinatura vier no mesmo diff que a
eliminação da duplicata, ninguém consegue dizer se um número mudou por causa do refactor ou do reuso.

**12. Os testes migram; não há teste de equivalência.** Depois que existe uma função só, um teste que
compara os dois caminhos afirma `f(x) == f(x)`: passa para sempre sem provar nada, e ainda dá a sensação
falsa de guardar a fronteira. O risco que sobra não é a conta divergir, é a **projeção** perder ou trocar
um campo — e é ela que merece asserção, no teste da tool.

---

## Plano de execução

**PR 1 — o tipo e o resolver.** Cria `DataScope` em `shared`, cria o resolver (validando e resolvendo),
troca os catorze métodos de service, deleta `EffectiveScope`, reduz o `AiScopeFactory` a um wrapper, e
elimina as oito cópias do lookup de vendedor. Mudança de comportamento esperada: **uma**, deliberada — nos
controllers que hoje validam menos que o `DashboardController`, adotar o resolver aperta a validação. Se
um teste mudar por causa disso, é achado, não ruído, e vai destacado na descrição da PR.

Entra também, independente de tudo o mais, o **teste-guarda do candidato B**: percorrer o registry e
falhar quando uma tool com `SELLER` em `allowedRoles` não filtra por vendedor. Hoje três tools só não
vazam entre vendedores porque o papel está fora daquele `Set.of(...)`; acrescentar um token ali parece uma
mudança de permissão e abre a unidade inteira. É pequeno, não depende deste refactor, e fecha o buraco agora.

**PR 2 — o funil.** Extrai `QuotationFunnel`, liga `DashboardService` e `ResumoDoFunilTool` nele, migra os
testes de agregação para o módulo.

**PR 3 — o financeiro.** ~~`SaudeFinanceiraTool` e `Cliente360Tool` passam a chamar `summary` e
projetar.~~ **Substituída — feita em 2026-09-01 na branch `refactor/financial-position`**, por um
módulo, e não por uma chamada a `summary`. Três motivos, achados ao implementar:

1. **`summary` não cobre o `Cliente360Tool`.** Não existe método de service para a posição acumulada de
   um associado — `aggregateByCustomer` só é alcançável pelo repositório. "Chamar `summary` e projetar"
   resolvia uma das duas cópias.
2. **`summary` devolve `FinancialSummaryResponse`,** DTO HTTP com mapas de chave `String`. Projetar a
   tool a partir dele acopla o payload do modelo à forma da API — exatamente o que a decisão 7 recusa.
3. **É o mesmo movimento da decisão 6.** O funil ganhou `QuotationFunnel`; o financeiro era o único dos
   três a não ganhar módulo, sem motivo que sobrevivesse aos dois pontos acima.

O que entrou: `FinancialPositionService` (interface de dois métodos, `ofUnit`/`ofCustomer`), o valor de
domínio `FinancialPosition`, o `DateRange` e a projeção tipada `FinancialAggregateRow` — que aposenta o
`List<Object[]>` das quatro agregações e as três cópias de `toBigDecimal`. `FinancialEntryService`,
`SaudeFinanceiraTool` e `Cliente360Tool` passam a chamar o módulo; nenhuma resposta externa mudou.

**Efeito na PR 1:** menor. As duas linhas do financeiro saem da tabela de defeitos, e o
`FinancialPositionService` recebe `unitId`/`sellerId` soltos — **deliberadamente sem um record de escopo
próprio**, para não criar o terceiro que a decisão 9 combate. Quando o `DataScope` existir, os dois
métodos passam a recebê-lo.

---

## O que este trabalho não faz

- **Não unifica os quatro mecanismos de escopo das tools** (candidato B). Ele os encolhe de graça — uma
  tool que chama o service para de escolher mecanismo — mas as tools que seguem falando com repositório
  ficam como estão. Exceção: o teste-guarda, que entra no PR 1.
- **Não toca nas três duplicatas de máquina de estados** (decisão 1).
- **Não mexe no `ToolGateway`.** Ele é o módulo mais profundo do repositório e não é parte do problema.
- **Não altera `LeadService.updateStatus`**, o único método cujo principal carrega algo além de escopo.

## Riscos conhecidos

- **Transação a partir da thread da IA:** verificado. A tool é um bean Spring invocado via proxy, então a
  `@Transactional(readOnly = true)` abre na própria thread do `aiToolExecutor` e o método do service entra
  nela por `REQUIRED`. Com `open-in-view=false` isso importa; o módulo extraído precisa herdar o mesmo
  `readOnly` que hoje está no nível da classe do `DashboardService`.
- **O PR 1 é largo e mecânico.** O compilador guia, mas são catorze assinaturas, seis controllers e os
  testes correspondentes. É o preço de não deixar duas convenções coexistindo por tempo indeterminado.
