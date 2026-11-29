# language: pt
# Exemplos: critérios de aceitação de UC22, diagrama de sequência («4 · Final validation») e protótipo
# web (ecrã E10 «Validação final» e os seus dois pedidos nesse passo: AC-2026-0122 de Pedro Sousa, com
# as datas a coincidir, e AC-2026-0119 de Marta Lopes, com as datas que não coincidem).
# Desenho: docs/uc22-validate-close-design.md.
#
# Substitutos, como em UC17 e UC18: UC13 (o pedido é criado por um passo de teste), UC15 (as despesas e
#   o certificado são escritos pelo passo de teste, na forma que o desenho define; ficheiros num
#   armazenamento temporário), UC27 (caixa de tarefas mínima), UC01 (o diretório de contas do teste).
# @wip até a equipa rever este rascunho e os passos existirem.
@UC22 @wip
Funcionalidade: Validar e fechar um procedimento
  Como revisor no passo de validação final,
  quero verificações automáticas antes de fechar um pedido,
  para não fechar um pedido com datas que não coincidem ou sem comprovativos.

  # Pessoas: as do protótipo. As unidades e chefias de Pedro Sousa e Marta Lopes são as dos seus
  #   pedidos no protótipo. «Segundo RH» não existe no protótipo: é um segundo membro de «RH · Formação»,
  #   preciso para «quem chega tarde é avisado». A substituir por uma pessoa que a equipa defina.
  # As datas do protótipo são relativas ao dia em que é aberto; aqui estão fixadas a partir de 22/11/2026.
  Contexto:
    Dado que o Entra ID da organização tem estas contas
      | nome          | unidade                     | cargo                         | chefia       | grupos                                                       |
      | Ana Ferreira  | Divisão de Obras Municipais | Técnica Superior              | Rui Matos    | Todos os trabalhadores, Divisão de Obras Municipais          |
      | Rui Matos     | Divisão de Obras Municipais | Chefe de Divisão              | Helena Costa | Todos os trabalhadores, Chefias, Divisão de Obras Municipais |
      | Pedro Sousa   | Divisão de Ambiente         | Técnico Superior              | Luísa Prata  | Todos os trabalhadores, Divisão de Ambiente                  |
      | Luísa Prata   | Divisão de Ambiente         | Chefe de Divisão              |              | Todos os trabalhadores, Chefias, Divisão de Ambiente         |
      | Marta Lopes   | Divisão de Educação         | Técnica Superior              | Nuno Barros  | Todos os trabalhadores, Divisão de Educação                  |
      | Nuno Barros   | Divisão de Educação         | Chefe de Divisão              |              | Todos os trabalhadores, Chefias, Divisão de Educação         |
      | Carla Dias    | Divisão Financeira          | Técnica da Divisão Financeira | Rui Matos    | Todos os trabalhadores, Divisão Financeira                   |
      | Joana Pires   | Recursos Humanos            | Técnica de Recursos Humanos   | Rui Matos    | Todos os trabalhadores, Recursos Humanos, RH · Formação      |
      | Segundo RH    | Recursos Humanos            | Técnico de Recursos Humanos   | Rui Matos    | Todos os trabalhadores, Recursos Humanos, RH · Formação      |
      | Sofia Almeida | Modernização Administrativa | Gestora de workflows          | Rui Matos    | Todos os trabalhadores                                       |
    # Os motivos são os do protótipo, como em UC18.
    E o workflow "Ajudas de custo" tem o percurso
      | passo                  | tratado por                      | motivos para devolver                                                                  | motivos para rejeitar                          |
      | Pedido                 | Todos os trabalhadores           |                                                                                        |                                                |
      | Validação da chefia    | Chefias da unidade do requerente | Preenchido incorretamente; Falta documento comprovativo                                | Deslocação não autorizada; Fora do prazo legal |
      | Verificação financeira | Divisão Financeira               | Preenchido incorretamente; Falta documento comprovativo                                | Despesa não elegível                           |
      | Validação final        | RH · Formação                    | Falta o certificado de presença ou não está válido; Datas do certificado não coincidem | Fora do prazo legal                            |
    E Pedro Sousa submeteu o pedido "AC-2026-0122" para "Ajudas de custo" com
      | campo                 | resposta                                |
      | Motivo                | Formação                                |
      | Destino               | Coimbra                                 |
      | Descrição             | Ação de formação «Segurança em obra»    |
      | Partida               | 23/10/2026 08:00                        |
      | Regresso              | 24/10/2026 18:30                        |
      | Início do certificado | 23/10/2026                              |
      | Fim do certificado    | 24/10/2026                              |
      | Transporte            | Viatura própria                         |
      | NIF                   | 211 908 374                             |
      | IBAN                  | PT50 0018 0003 3456 1234 0987 1         |
    # As despesas e o certificado são de UC15 (por construir): UC22 define o que precisa deles (ver o desenho).
    E com as despesas
      | tipo        | descrição                 | data       | valor   | comprovativo          |
      | Quilómetros | 120 km em viatura própria | 23/10/2026 | 43,20 € | mapa_quilometros.pdf  |
      | Alojamento  | 1 noite                   | 23/10/2026 | 62,00 € | fatura_alojamento.pdf |
    E com o certificado de presença "certificado_presenca.pdf"
    E Marta Lopes submeteu o pedido "AC-2026-0119" para "Ajudas de custo" com
      | campo                 | resposta                        |
      | Motivo                | Formação                        |
      | Destino               | Braga                           |
      | Descrição             | Congresso de Educação Inclusiva |
      | Partida               | 02/11/2026 07:45                |
      | Regresso              | 04/11/2026 20:00                |
      | Início do certificado | 02/11/2026                      |
      | Fim do certificado    | 03/11/2026                      |
      | Transporte            | Transportes públicos            |
      | NIF                   | 245 110 963                     |
      | IBAN                  | PT50 0010 0000 2233 4455 6677 8 |
    E com as despesas
      | tipo       | descrição                   | data       | valor    | comprovativo           |
      | Autocarro  | Aveiro – Braga, ida e volta | 02/11/2026 | 21,50 €  | bilhetes_autocarro.pdf |
      | Alojamento | 2 noites                    | 02/11/2026 | 118,00 € | fatura_hotel.pdf       |
    E com o certificado de presença "certificado_congresso.pdf"
    E os dois pedidos foram aprovados pela chefia de cada um e por Carla Dias, e estão em «Validação final»
    # Decidir exige ter aceitado a tarefa («Rever»), como em UC17.
    E Joana Pires aceitou os dois na sua caixa de tarefas

  Regra: O ecrã de validação final lista as verificações automáticas
    # As verificações são as do protótipo. Correm no servidor; o ecrã só as mostra. As datas comparam-se
    #   ao dia: o início do certificado com o dia da partida e o fim com o dia do regresso.
    # Comprovativos: os das despesas, sem o certificado de presença. O protótipo também contava o
    #   certificado («3 comprovativos juntos.»); aqui conta-se só o que comprova uma despesa.

    Cenário: Com as datas a coincidir, todas as verificações passam
      Quando Joana Pires abre o pedido "AC-2026-0122"
      Então vê as verificações automáticas
        | verificação                                         | resultado  |
        | As datas do certificado coincidem com a deslocação. | confirmado |
        | 2 comprovativos juntos.                             | confirmado |
        | Aprovado em todos os passos anteriores.             | confirmado |

    Cenário: Datas que não coincidem falham a verificação, e diz-se porquê
      Quando Joana Pires abre o pedido "AC-2026-0119"
      Então a verificação "As datas do certificado não coincidem com a deslocação." falha
      E diz "O certificado indica 02/11/2026 a 03/11/2026 e a deslocação foi de 02/11/2026 a 04/11/2026."

    Cenário: Um pedido sem despesas falha a verificação dos comprovativos
      Dado que o pedido "AC-2026-0122" não tem despesas
      Quando Joana Pires abre o pedido "AC-2026-0122"
      Então a verificação "Não há comprovativos." falha

    Cenário: Fora da validação final não há verificações
      Dado que Ana Ferreira submeteu o pedido "AC-2026-0147", que está em «Validação da chefia»
      Quando Rui Matos abre o pedido "AC-2026-0147"
      Então não vê verificações automáticas

  @browser
  Regra: Uma verificação que falha aparece a vermelho e a negrito, e o campo tem a etiqueta «Não coincide com a deslocação»
    # A cor não basta: cada verificação tem um ícone e, para leitores de ecrã, «Confirmado:» ou «Atenção:».
    # A etiqueta fica na data do certificado que não coincide (o protótipo tinha um só campo para as duas).

    Cenário: As datas que não coincidem ficam marcadas
      Quando Joana Pires revê o pedido "AC-2026-0119"
      Então a verificação "As datas do certificado não coincidem com a deslocação." aparece a vermelho e a negrito, com «Atenção:»
      E o campo "Fim do certificado" tem a etiqueta vermelha «Não coincide com a deslocação»
      E o campo "Início do certificado" não tem a etiqueta

    Cenário: Com as datas a coincidir, nenhum campo tem a etiqueta
      Quando Joana Pires revê o pedido "AC-2026-0122"
      Então nenhum campo tem a etiqueta «Não coincide com a deslocação»

  Regra: Com datas que não coincidem, fechar exige uma confirmação obrigatória, que explica porque é precisa
    # A confirmação é «Verifiquei o certificado e aceito as datas como estão», com a ajuda
    #   «Obrigatório para validar e fechar. Se não aceita as datas, use «Devolver para correção», em baixo.»
    # O servidor recusa fechar sem ela, mesmo que o pedido não venha do ecrã.

    Cenário: Fechar sem a confirmação é recusado
      Quando Joana Pires valida e fecha o pedido "AC-2026-0119" sem confirmar as datas
      Então é-lhe dito «Para fechar, confirme as datas ou devolva o pedido.»
      E o pedido continua em «Validação final», com Joana Pires, sem documento

    Cenário: Com a confirmação, o pedido fecha
      Quando Joana Pires valida e fecha o pedido "AC-2026-0119", confirmando as datas
      Então o procedimento "AC-2026-0119" está fechado

    Cenário: Com as datas a coincidir, não há confirmação a pedir
      Quando Joana Pires valida e fecha o pedido "AC-2026-0122"
      Então o procedimento "AC-2026-0122" está fechado

    @browser
    Cenário: O ecrã pede a confirmação e explica porquê
      Quando Joana Pires revê o pedido "AC-2026-0119"
      Então vê «Verifiquei o certificado e aceito as datas como estão», obrigatório
      E vê "Obrigatório para validar e fechar. Se não aceita as datas, use «Devolver para correção», em baixo."

    @browser
    Cenário: «Validar e fechar» sem a confirmação leva à confirmação
      Quando Joana Pires escolhe «Validar e fechar» no pedido "AC-2026-0119" sem confirmar as datas
      Então vê o erro «Para fechar, confirme as datas ou devolva o pedido.» junto à confirmação
      E a confirmação fica em foco

  @browser
  Regra: Como fechar não se desfaz, «Validar e fechar» pede uma confirmação antes de fechar
    # benny, 2026-11-29: o protótipo fechava logo; como fechar é definitivo, pede-se mais uma confirmação.
    # O texto é proposta. O foco começa em «Cancelar», a escolha que não muda nada. A confirmação é só
    #   do ecrã: o servidor fecha quando lhe pedem, com as mesmas regras.
    # Com datas que não coincidem, primeiro a caixa «Verifiquei o certificado…»; só depois a confirmação.

    Cenário: «Validar e fechar» pede confirmação, a dizer que não se desfaz
      Quando Joana Pires escolhe «Validar e fechar» no pedido "AC-2026-0122"
      Então vê a confirmação «Validar e fechar o procedimento?»
      E lê "AC-2026-0122 fica fechado e é gerada a ordem de reembolso. Um procedimento fechado não pode ser reaberto."
      E tem «Cancelar» e «Validar e fechar», com o foco em «Cancelar»

    Cenário: «Cancelar» não fecha
      Dado que Joana Pires escolheu «Validar e fechar» no pedido "AC-2026-0122"
      Quando escolhe «Cancelar»
      Então volta ao pedido "AC-2026-0122", em «Validar e fechar»
      E o pedido continua em «Validação final», com Joana Pires, sem documento

    Cenário: Confirmar fecha o procedimento
      Dado que Joana Pires escolheu «Validar e fechar» no pedido "AC-2026-0122"
      Quando confirma com «Validar e fechar»
      Então volta à caixa de tarefas com o aviso «Procedimento fechado»

    Cenário: Sem a caixa das datas, a confirmação não aparece
      Quando Joana Pires escolhe «Validar e fechar» no pedido "AC-2026-0119" sem confirmar as datas
      Então não vê a confirmação «Validar e fechar o procedimento?»
      E vê o erro «Para fechar, confirme as datas ou devolva o pedido.» junto à caixa das datas

  Regra: Quem valida no fim também pode devolver ou rejeitar o pedido (UC18)
    # As regras de devolver e rejeitar são as de UC18; aqui só se mostra que estão neste passo.

    Cenário: Devolver por «Datas do certificado não coincidem»
      Quando Joana Pires devolve o pedido "AC-2026-0119" por "Datas do certificado não coincidem"
      Então o pedido volta para Marta Lopes para correção
      E não há documento de "AC-2026-0119"

    Cenário: Rejeitar o pedido
      Quando Joana Pires rejeita o pedido "AC-2026-0119" por "Fora do prazo legal", com a mensagem "Pedido entregue fora do prazo."
      Então o procedimento "AC-2026-0119" termina como rejeitado
      E não há documento de "AC-2026-0119"

    @browser
    Cenário: Os botões da validação final acabam em «Validar e fechar»
      Quando Joana Pires revê o pedido "AC-2026-0122"
      Então os botões de decisão são «Devolver para correção», «Rejeitar o pedido» e «Validar e fechar», com «Validar e fechar» como principal
      E por baixo de «Validar e fechar» lê "Fecha o procedimento e gera a ordem de reembolso."
      E não há «Aprovar»

  Regra: Fechar gera o documento final, a ordem de reembolso, e arquiva o procedimento
    # O PDF é gerado uma vez, ao fechar, com o papel timbrado da CMA, e guardado. Nunca é gerado de novo.
    # Fechar é tudo ou nada: ou o procedimento fica fechado e com o seu documento, ou nada muda.
    # Os montantes: 47,65 € por dia (o valor do protótipo), contando os dias da deslocação, com o da
    #   partida e o do regresso, mesmo quando as datas do certificado foram aceites como estão.
    # O requerente aparece como estava ao submeter; quem fecha, como está ao fechar.

    Cenário: Fechar guarda a ordem de reembolso
      Quando Joana Pires valida e fecha o pedido "AC-2026-0122" a 22/11/2026
      Então o procedimento "AC-2026-0122" está fechado, com o documento "ordem_reembolso_AC-2026-0122.pdf"
      E o documento mostra
        | linha                    | valor                                                  |
        | Requerente               | Pedro Sousa (Técnico Superior)                         |
        | Unidade orgânica         | Divisão de Ambiente                                    |
        | NIF                      | 211 908 374                                            |
        | IBAN                     | PT50 0018 0003 3456 1234 0987 1                        |
        | Deslocação               | Coimbra · Formação                                     |
        | Período                  | 23/10/2026 08:00 a 24/10/2026 18:30                    |
        | Ajudas de custo · 2 dias | 95,30 €                                                |
        | Despesas com fatura      | 105,20 €                                               |
        | Total a reembolsar       | 200,50 €                                               |
        | Validado por             | Joana Pires (Técnica de Recursos Humanos) a 22/11/2026 |

    Cenário: Com as datas aceites como estão, pagam-se os dias da deslocação
      Quando Joana Pires valida e fecha o pedido "AC-2026-0119", confirmando as datas
      Então o documento de "AC-2026-0119" mostra "Ajudas de custo · 3 dias" como "142,95 €"
      E mostra "Despesas com fatura" como "139,50 €"
      E mostra "Total a reembolsar" como "282,45 €"

    Cenário: Só quem trata a validação final fecha
      Quando Carla Dias valida e fecha o pedido "AC-2026-0122"
      Então não lhe é permitido
      E o pedido continua em «Validação final», sem documento

    Cenário: Quem chega depois do fecho é avisado de quem fechou
      Dado que Joana Pires validou e fechou o pedido "AC-2026-0122"
      Quando Segundo RH valida e fecha o pedido "AC-2026-0122"
      Então é-lhe dito «Este pedido já foi tratado por Joana Pires, Técnica de Recursos Humanos.»
      E o pedido "AC-2026-0122" já não está na caixa de tarefas de Joana Pires nem de Segundo RH

    Cenário: Fechar duas vezes seguidas fecha uma só vez
      # Por exemplo, um duplo clique: a segunda vez responde como a primeira.
      Quando Joana Pires valida e fecha o pedido "AC-2026-0122" duas vezes seguidas
      Então as duas vezes o procedimento "AC-2026-0122" está fechado
      E há um só documento e um só registo do fecho no histórico

    Cenário: Fechar não se desfaz
      Dado que Joana Pires validou e fechou o pedido "AC-2026-0122"
      Quando ela tenta desfazer o fecho
      Então é-lhe dito «Um procedimento fechado não pode ser reaberto.»
      E o procedimento continua fechado, com o mesmo documento

    Cenário: Depois do fecho, a decisão do passo anterior já não se desfaz
      Dado que Joana Pires validou e fechou o pedido "AC-2026-0122"
      Quando Carla Dias desfaz a sua aprovação
      Então é-lhe dito «Já não é possível desfazer: o pedido já foi tratado no passo «Validação final».»
      E o procedimento continua fechado, com o mesmo documento

    Cenário: Se a aprovação anterior foi desfeita entretanto, o pedido não fecha
      # Desfazer em UC17 retira a tarefa seguinte, mesmo que alguém a tenha aceitado.
      Dado que Carla Dias desfez a sua aprovação do pedido "AC-2026-0122"
      Quando Joana Pires valida e fecha o pedido "AC-2026-0122"
      Então é-lhe dito «Aguarde um momento, Carla Dias, Técnica da Divisão Financeira, está a alterar o passo anterior.»
      E o pedido está em «Verificação financeira», sem documento

    Cenário: Se o documento não pode ser gerado, o pedido não fecha
      Dado que a geração de documentos está a falhar
      Quando Joana Pires valida e fecha o pedido "AC-2026-0122"
      Então é-lhe dito «Não foi possível fechar o pedido. Tente outra vez daqui a pouco.»
      E o pedido continua em «Validação final», com Joana Pires, sem documento
      E o histórico não regista o fecho

    # Fechar ao mesmo tempo que a aprovação anterior é desfeita: só um dos dois acontece, e um pedido
    #   fechado tem sempre o seu documento (FinalValidationIT).

  Regra: Aparece o aviso «Procedimento fechado» com «Ver documento»
    # Sem «Desfazer»: fechar é definitivo (benny, 2026-11-29).

    @browser
    Cenário: O aviso de fecho oferece «Ver documento» e não «Desfazer»
      Quando Joana Pires escolhe «Validar e fechar» no pedido "AC-2026-0122" e confirma
      Então volta à caixa de tarefas com o aviso «Procedimento fechado»
      E o aviso diz "AC-2026-0122: foi gerado o documento final. Pedro Sousa (Técnico Superior) já o pode transferir."
      E o aviso oferece «Ver documento» e não oferece «Desfazer»

  Regra: O fecho fica registado no histórico (UC25)
    # As entradas são as do protótipo. A menção às datas aceites como estão não está no protótipo:
    #   é uma proposta, para o histórico dizer que as datas foram aceites assim.

    Cenário: Fechar acrescenta duas entradas ao histórico
      Quando Joana Pires valida e fecha o pedido "AC-2026-0122"
      Então as entradas mais recentes do histórico, com a data e a hora do fecho, são
        | entrada                                                                   |
        | Documento gerado: ordem_reembolso_AC-2026-0122.pdf                        |
        | Joana Pires, Técnica de Recursos Humanos, validou e fechou o procedimento |

    Cenário: Fechar com as datas aceites como estão fica registado
      Quando Joana Pires valida e fecha o pedido "AC-2026-0119", confirmando as datas
      Então o histórico mostra "Joana Pires, Técnica de Recursos Humanos, validou e fechou o procedimento, aceitando as datas do certificado como estão"
