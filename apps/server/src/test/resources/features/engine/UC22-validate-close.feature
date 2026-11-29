# language: pt
# Exemplos: critérios de aceitação de UC22, diagrama de sequência («4 · Final validation») e protótipo
# web (ecrã E10 «Validação final», pedido AC-2026-0147 de UC17 e a sua versão corrigida).
# Desenho: docs/uc22-validate-close-design.md.
# @wip até a equipa rever este rascunho e os passos existirem.
@UC22 @wip
Funcionalidade: Validar e fechar um procedimento
  Como revisor no passo de validação final,
  quero verificações automáticas antes de fechar um pedido,
  para não fechar um pedido com datas que não coincidem ou sem comprovativos.

  # Pessoas: as personas do protótipo. «Segundo RH» não existe no protótipo: é um segundo membro de
  #   «RH · Formação», preciso para «o primeiro a agir ganha». A substituir por uma pessoa que a equipa defina.
  # As datas são as do pedido AC-2026-0147 de UC17, fixadas a partir de 22/11/2026.
  Contexto:
    Dado que o Entra ID da organização tem estas contas
      | nome          | unidade                     | cargo                         | chefia       | grupos                                                       |
      | Ana Ferreira  | Divisão de Obras Municipais | Técnica Superior              | Rui Matos    | Todos os trabalhadores, Divisão de Obras Municipais          |
      | Rui Matos     | Divisão de Obras Municipais | Chefe de Divisão              | Helena Costa | Todos os trabalhadores, Chefias, Divisão de Obras Municipais |
      | Carla Dias    | Divisão Financeira          | Técnica da Divisão Financeira | Rui Matos    | Todos os trabalhadores, Divisão Financeira                   |
      | Joana Pires   | Recursos Humanos            | Técnica de Recursos Humanos   | Rui Matos    | Todos os trabalhadores, Recursos Humanos, RH · Formação      |
      | Segundo RH    | Recursos Humanos            | Técnico de Recursos Humanos   | Rui Matos    | Todos os trabalhadores, Recursos Humanos, RH · Formação      |
      | Sofia Almeida | Modernização Administrativa | Gestora de workflows          | Rui Matos    | Todos os trabalhadores                                       |
    E o workflow "Ajudas de custo" tem o percurso
      | passo                  | tratado por                      | motivos para devolver                    | motivos para rejeitar |
      | Pedido                 | Todos os trabalhadores           |                                          |                       |
      | Validação da chefia    | Chefias da unidade do requerente | Preenchido incorretamente                |                       |
      | Verificação financeira | Divisão Financeira               |                                          |                       |
      | Validação final        | RH · Formação                    | Datas do certificado não coincidem       | Deslocação não autorizada |
    E Ana Ferreira submeteu o pedido "AC-2026-0147" para "Ajudas de custo" com
      | campo                | resposta                        |
      | Motivo               | Formação                        |
      | Destino              | Lisboa                          |
      | Descrição            | Formação em Contratação Pública |
      | Partida              | 08/11/2026 07:30                |
      | Regresso             | 10/11/2026 19:40                |
      | Datas do certificado | 08/11/2026 a 09/11/2026         |
      | Transporte           | Transportes públicos            |
      | NIF                  | 234 567 418                     |
      | IBAN                 | PT50 0035 0000 1234 5678 9015 4 |
    # As despesas são de UC15 (por construir): UC22 define o que precisa delas (ver o desenho).
    E com as despesas
      | tipo       | descrição       | data       | valor   | comprovativo        |
      | Comboio    | Aveiro – Lisboa | 08/11/2026 | 24,10 € | bilhete_comboio.pdf |
      | Alojamento | 1 noite         | 08/11/2026 | 68,00 € | fatura_hotel.pdf    |
    E com o certificado de presença "certificado_presenca.pdf"
    E o pedido foi aprovado por Rui Matos e Carla Dias e está em «Validação final»

  Regra: O ecrã de validação final lista as verificações automáticas
    # As verificações são as do protótipo. Correm no servidor (o plugin de validação final); o ecrã
    #   só as mostra. As datas comparam-se ao dia: o início do certificado com o dia da partida e o
    #   fim com o dia do regresso.
    # Comprovativos: os das despesas da versão mais recente do pedido; o certificado não conta.

    Cenário: Com as datas a coincidir, todas as verificações passam
      Dado que Ana Ferreira corrigiu "Regresso" para "09/11/2026 19:10", na versão 2 do pedido
      Quando Joana Pires abre o pedido "AC-2026-0147"
      Então vê as verificações automáticas
        | verificação                                        | resultado  |
        | As datas do certificado coincidem com a deslocação. | confirmado |
        | 2 comprovativos juntos.                            | confirmado |
        | Aprovado em todos os passos anteriores.            | confirmado |

    Cenário: Datas que não coincidem falham a verificação
      Quando Joana Pires abre o pedido "AC-2026-0147"
      Então a verificação "As datas do certificado não coincidem com a deslocação." falha
      E diz "O certificado indica 08/11/2026 a 09/11/2026 e a deslocação foi de 08/11/2026 a 10/11/2026."

    Cenário: Um pedido sem comprovativos falha a verificação
      Dado que o pedido "AC-2026-0147" não tem despesas
      Quando Joana Pires abre o pedido "AC-2026-0147"
      Então a verificação "Não há comprovativos." falha

    Cenário: As verificações só aparecem na validação final
      Dado que o pedido "AC-2026-0147" está em «Verificação financeira»
      Quando Carla Dias abre o pedido "AC-2026-0147"
      Então não vê verificações automáticas

  @browser
  Regra: Uma verificação que falha aparece a vermelho e a negrito, e o campo tem a etiqueta «Não coincide com a deslocação»
    # A cor não basta: cada verificação tem um ícone e, para leitores de ecrã, «Confirmado:» ou «Atenção:».

    Cenário: As datas que não coincidem ficam marcadas
      Quando Joana Pires revê o pedido "AC-2026-0147"
      Então a verificação "As datas do certificado não coincidem com a deslocação." aparece a vermelho e a negrito, com «Atenção:»
      E o campo "Datas do certificado" tem a etiqueta vermelha «Não coincide com a deslocação»

    Cenário: Com as datas a coincidir, o campo não tem etiqueta
      Dado que Ana Ferreira corrigiu "Regresso" para "09/11/2026 19:10", na versão 2 do pedido
      Quando Joana Pires revê o pedido "AC-2026-0147"
      Então o campo "Datas do certificado" não tem a etiqueta «Não coincide com a deslocação»

  Regra: Com datas que não coincidem, fechar exige uma confirmação obrigatória, que explica porque é precisa
    # A confirmação é «Verifiquei o certificado e aceito as datas como estão», com a ajuda
    #   «Obrigatório para validar e fechar. Se não aceita as datas, use «Devolver para correção», em baixo.»
    # O servidor recusa fechar sem ela, mesmo que o pedido venha de fora do ecrã.

    Cenário: Fechar sem a confirmação é recusado
      Quando Joana Pires valida e fecha o pedido "AC-2026-0147" sem confirmar as datas
      Então é-lhe dito «Para fechar, confirme as datas ou devolva o pedido.»
      E o pedido continua em «Validação final», sem documento

    Cenário: Com a confirmação, o pedido fecha
      Quando Joana Pires valida e fecha o pedido "AC-2026-0147", confirmando as datas
      Então o procedimento está fechado

    Cenário: Com as datas a coincidir, não há confirmação a pedir
      Dado que Ana Ferreira corrigiu "Regresso" para "09/11/2026 19:10", na versão 2 do pedido
      Quando Joana Pires valida e fecha o pedido "AC-2026-0147"
      Então o procedimento está fechado

    @browser
    Cenário: O ecrã pede a confirmação e explica porquê
      Quando Joana Pires revê o pedido "AC-2026-0147"
      Então vê «Verifiquei o certificado e aceito as datas como estão», obrigatório
      E vê "Obrigatório para validar e fechar. Se não aceita as datas, use «Devolver para correção», em baixo."

    @browser
    Cenário: «Validar e fechar» sem a confirmação leva à confirmação
      Quando Joana Pires escolhe «Validar e fechar» no pedido "AC-2026-0147" sem confirmar as datas
      Então vê o erro «Para fechar, confirme as datas ou devolva o pedido.» junto à confirmação
      E a confirmação fica em foco

  Regra: Quem valida no fim também pode devolver ou rejeitar o pedido (UC18)
    # As regras de devolver e rejeitar são as de UC18; aqui só se mostra que estão neste passo.

    Cenário: Devolver por «Datas do certificado não coincidem»
      Quando Joana Pires devolve o pedido "AC-2026-0147" por "Datas do certificado não coincidem"
      Então o pedido volta para Ana Ferreira para correção
      E não é gerado documento

    Cenário: Rejeitar o pedido
      Quando Joana Pires rejeita o pedido "AC-2026-0147" por "Deslocação não autorizada", com a mensagem "Sem autorização prévia."
      Então o procedimento termina como rejeitado
      E não é gerado documento

    @browser
    Cenário: Os botões da validação final acabam em «Validar e fechar»
      Quando Joana Pires revê o pedido "AC-2026-0147"
      Então os botões de decisão são «Devolver para correção», «Rejeitar o pedido» e «Validar e fechar», com «Validar e fechar» como principal
      E por baixo de «Validar e fechar» lê "Fecha o procedimento e gera a ordem de reembolso."

  Regra: Fechar gera o documento final, a ordem de reembolso, e arquiva o procedimento
    # O PDF é gerado uma vez, ao fechar, com o papel timbrado da CMA, e guardado. Nunca é gerado de novo.
    # Fechar é tudo ou nada: ou o procedimento fica fechado e com o seu documento, ou nada muda.
    # Os montantes: 47,65 € por dia de deslocação (o valor do protótipo), contados pelas datas da
    #   deslocação, mesmo quando as datas do certificado foram aceites como estão.

    Cenário: Fechar guarda a ordem de reembolso
      Dado que Ana Ferreira corrigiu "Regresso" para "09/11/2026 19:10", na versão 2 do pedido
      Quando Joana Pires valida e fecha o pedido "AC-2026-0147" a 22/11/2026
      Então o procedimento "AC-2026-0147" está fechado, com o documento "ordem_reembolso_AC-2026-0147.pdf"
      E o documento mostra
        | linha                       | valor                                                    |
        | Requerente                  | Ana Ferreira (Técnica Superior)                          |
        | Unidade orgânica            | Divisão de Obras Municipais                              |
        | NIF                         | 234 567 418                                              |
        | IBAN                        | PT50 0035 0000 1234 5678 9015 4                          |
        | Deslocação                  | Lisboa · Formação                                        |
        | Período                     | 08/11/2026 07:30 a 09/11/2026 19:10                      |
        | Ajudas de custo · 2 dias    | 95,30 €                                                  |
        | Despesas com fatura         | 92,10 €                                                  |
        | Total a reembolsar          | 187,40 €                                                 |
        | Validado por                | Joana Pires (Técnica de Recursos Humanos) a 22/11/2026   |

    Cenário: Um procedimento fechado sai da caixa de tarefas e não pode ser decidido de novo
      Dado que Joana Pires validou e fechou o pedido "AC-2026-0147", confirmando as datas
      Quando Segundo RH valida e fecha o pedido "AC-2026-0147", confirmando as datas
      Então é-lhe dito «Este pedido já foi tratado por Joana Pires, Técnica de Recursos Humanos.»
      E o pedido "AC-2026-0147" já não está na caixa de tarefas de Joana Pires nem de Segundo RH

    Cenário: Com as datas aceites como estão, pagam-se os dias da deslocação
      Quando Joana Pires valida e fecha o pedido "AC-2026-0147", confirmando as datas
      Então o documento mostra "Ajudas de custo · 3 dias" como "142,95 €"
      E mostra "Total a reembolsar" como "235,05 €"

    Cenário: Fechar não se desfaz
      Dado que Joana Pires validou e fechou o pedido "AC-2026-0147", confirmando as datas
      Quando ela tenta desfazer o fecho
      Então é recusado
      E o procedimento continua fechado, com o mesmo documento

    Cenário: Se o documento não pode ser gerado, o pedido não fecha
      Dado que a geração de documentos está a falhar
      Quando Joana Pires valida e fecha o pedido "AC-2026-0147", confirmando as datas
      Então é-lhe dito «Não foi possível fechar o pedido. Tente outra vez daqui a pouco.»
      E o pedido continua em «Validação final», na tarefa de Joana Pires, sem documento
      E o histórico não regista o fecho

    # Dois validadores a fechar ao mesmo tempo: só um fecha, e só há um documento (FinalValidationIT).

  Regra: Aparece o aviso «Procedimento fechado» com «Ver documento»
    # Sem «Desfazer»: fechar é definitivo (benny, 2026-11-29).

    @browser
    Cenário: O aviso de fecho oferece «Ver documento» e não «Desfazer»
      Quando Joana Pires escolhe «Validar e fechar» no pedido "AC-2026-0147", confirmando as datas
      Então volta à caixa de tarefas com o aviso «Procedimento fechado»
      E o aviso diz "AC-2026-0147: foi gerado o documento final. Ana Ferreira (Técnica Superior) já o pode transferir."
      E o aviso oferece «Ver documento» e não oferece «Desfazer»

  Regra: O fecho fica registado no histórico (UC25)
    # As entradas são as do protótipo. A menção à confirmação das datas não está no protótipo:
    #   proposta, para o histórico dizer que as datas foram aceites como estavam.

    Cenário: Fechar acrescenta duas entradas ao histórico
      Dado que Ana Ferreira corrigiu "Regresso" para "09/11/2026 19:10", na versão 2 do pedido
      Quando Joana Pires valida e fecha o pedido "AC-2026-0147"
      Então as entradas mais recentes do histórico, com a data e a hora do fecho, são
        | entrada                                                                     |
        | Documento gerado: ordem_reembolso_AC-2026-0147.pdf                          |
        | Joana Pires, Técnica de Recursos Humanos, validou e fechou o procedimento   |

    Cenário: Fechar com datas que não coincidem fica registado com a confirmação
      Quando Joana Pires valida e fecha o pedido "AC-2026-0147", confirmando as datas
      Então o histórico mostra "Joana Pires, Técnica de Recursos Humanos, validou e fechou o procedimento, aceitando as datas do certificado como estão"
