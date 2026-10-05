# Star Next — proteção veicular associativista

A plataforma opera a jornada de empresas de proteção veicular associativista: uma pessoa pede um preço
para proteger seu veículo, vira associada, e um dia aciona a proteção. Este glossário fixa as palavras
dessa jornada. Quando duas palavras disputam o mesmo conceito, aqui está a que vale.

## Language

### Participantes

**Operadora**:
A empresa de proteção veicular que usa a plataforma para operar seu negócio. É quem contrata a Star Next.
_Avoid_: cliente, empresa, associação (a associação é a forma jurídica, não o papel na plataforma)

**Unidade**:
Uma filial regional de uma operadora. Toda operação acontece dentro de uma unidade, e é a unidade que
delimita o que a maior parte das pessoas enxerga.
_Avoid_: filial, sucursal, loja

**Associado**:
A pessoa que contrata a proteção para seu veículo. É o cliente final da operadora, não da Star Next.
_Avoid_: cliente, segurado, protegido, beneficiário

**Vendedor**:
A pessoa da unidade que atende associados e conduz cotações. Enxerga apenas os próprios registros.
_Avoid_: corretor, consultor, agente

### Jornada

**Cotação**:
O pedido de preço de um associado em potencial para proteger um veículo específico. Nasce pendente,
é aprovada ou recusada, e expira se ninguém decidir.
_Avoid_: orçamento, simulação, proposta

**Contrato**:
O vínculo ativo entre a operadora e o associado, criado quando uma cotação aprovada é convertida.
_Avoid_: apólice, adesão, plano

**Sinistro**:
O acionamento da proteção por um associado após um evento com o veículo. Percorre análise até ser pago
ou negado.
_Avoid_: ocorrência, evento, claim

**Funil de cotação**:
As cotações de um período distribuídas pelos estágios que atravessam, e a taxa de conversão que resulta
disso. É o retrato de quanto do interesse vira contrato.
_Avoid_: estatísticas de cotação, resumo de cotações, quotation stats

### Preço

**Categoria declarada**:
O tipo de veículo que o associado (ou o vendedor) informa ao pedir a cotação: carro, utilitário ou moto,
junto com o uso — particular ou comercial. É uma resposta de quem pede, não uma faixa de preço.
_Avoid_: categoria (sozinha), categoria do veículo

**Categoria de preço**:
A classe que decide qual regra de preço se aplica: normal, especial, utilitário ou moto. Ninguém a
escolhe — ela é calculada a partir da categoria declarada, do uso e do tipo de veículo que a placa
revela, nesta ordem de força: moto ou caminhão identificados pela placa; depois o declarado (utilitário,
moto); depois o uso comercial, que torna **especial** o carro de aplicativo, táxi ou frota; e, na falta de
tudo isso, **normal**. É ela que define também o valor FIPE máximo aceito.
_Avoid_: categoria (sozinha), tipo de veículo, classe

**Regra de preço**:
A linha da tabela de preços de uma unidade que, para uma categoria de preço e uma faixa de valor FIPE,
fixa a mensalidade e a participação. Uma cotação sem regra que a cubra não tem preço.
_Avoid_: tabela (para a linha), faixa, plano

**Mensalidade**:
O valor mensal que o associado paga pela proteção. Vem da regra de preço.
_Avoid_: parcela, prêmio, taxa mensal

**Participação**:
O valor fixo — não um percentual — que a regra de preço associa à proteção do veículo e que a cotação
mostra ao associado. Pode não existir. ⚠️ Significado de negócio em aberto: o material de produto a
descreve como contribuição ao rateio do mutualismo, e o uso corrente no setor é o valor arcado no
sinistro; o sistema hoje só a exibe, sem usá-la em nenhum cálculo.

**Adesão**:
O valor cobrado uma vez, na entrada do associado: um percentual do valor FIPE do veículo — a **taxa de
adesão** — com o **desconto de adesão** aplicado por cima. As duas taxas são da operadora, valem para
todas as suas unidades, e a cotação guarda as que estavam em vigor quando foi feita.
_Avoid_: taxa de entrada, matrícula, inscrição

### Escopo

**Escopo de dados**:
O recorte de registros que uma pessoa enxerga, dado quem ela é: os próprios registros para um vendedor,
os da sua unidade para quem a administra, os da operadora inteira para quem a dirige. É uma pergunta
sobre *quais linhas*, não sobre *o que a pessoa pode fazer* — esta segunda é autorização, e é decidida
antes, em outro lugar.
_Avoid_: permissão, papel, contexto do usuário, filtro de tenant
