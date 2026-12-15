# Draft for team review: the examples come from the acceptance criteria of issue #33, the
# verification session with Pedro (2026-11-22) and the web prototype and mockup (people, request
# AC-2026-0147 and its corrected version 2). No Example Mapping was run yet.
#
# The requests, tasks and history are UC13's tables (#65, Dinis): the answers are kept by the id of
# the form's question (UC04), with dates as ISO 8601, and the steps below write them as the screen
# shows them.
#
# Stand-ins, until their owners build them (each marked in the code for its owner):
#   - UC13 (Dinis): the request is created by a test step, not by the request form.
#   - UC01 (Daniel): who is in each group and unit comes from the test's directory of accounts.
#   - UC15 (Dinis): files are kept by a temporary store in the database, behind the Files interface.
#   - UC27 (Daniel): the inbox is a minimal list: reference, requester, step and «Rever».
@UC17
Feature: Approve a document
  As a Reviewer,
  I want to approve a request in a couple of clicks from my inbox,
  so that it moves on without delay.

  # People: Ana Ferreira, Rui Matos, Carla Dias and Sofia Almeida are the mockup's personas, as they are.
  # Segunda Chefia is a placeholder, not in the mockup: a second «Chefias» member of Ana's unit,
  #   needed for «every candidate sees the task» and «the first to act wins». To be replaced by a
  #   person the team defines.
  Background:
    Given these people work in the organization
      | name           | unit                        | job title                     | manager      | groups                                                       |
      | Rui Matos      | Divisão de Obras Municipais | Chefe de Divisão              | Helena Costa | Todos os trabalhadores, Chefias, Divisão de Obras Municipais |
      | Segunda Chefia | Divisão de Obras Municipais | Chefe de Divisão              | Helena Costa | Todos os trabalhadores, Chefias, Divisão de Obras Municipais |
      | Ana Ferreira   | Divisão de Obras Municipais | Técnica Superior              | Rui Matos    | Todos os trabalhadores, Divisão de Obras Municipais          |
      | Carla Dias     | Divisão Financeira          | Técnica da Divisão Financeira | Rui Matos    | Todos os trabalhadores, Divisão Financeira                   |
      | Joana Pires    | Recursos Humanos            | Técnica de Recursos Humanos   | Rui Matos    | Todos os trabalhadores, Recursos Humanos, RH · Formação      |
      | Sofia Almeida  | Modernização Administrativa | Gestora de workflows          | Rui Matos    | Todos os trabalhadores                                       |
    And the workflow "Ajudas de custo" has the path
      | step                   | handled by                       | reasons to return                                                                      | reasons to reject                              |
      | Pedido                 | Todos os trabalhadores           |                                                                                        |                                                |
      | Validação da chefia    | Chefias da unidade do requerente | Preenchido incorretamente; Falta documento comprovativo                                | Deslocação não autorizada; Fora do prazo legal |
      | Verificação financeira | Divisão Financeira               | Preenchido incorretamente; Falta documento comprovativo                                | Despesa não elegível                           |
      | Validação final        | RH · Formação                    | Falta o certificado de presença ou não está válido; Datas do certificado não coincidem | Fora do prazo legal                            |
    # The mockup gives its dates relative to the day it is opened (Partida 14 days before, at 07:30;
    #   Regresso 12 days before, at 19:40; corrected to 13 days before, at 19:10; the certificate's
    #   dates 14 and 13 days before). They are fixed here from 22/11/2026, the day this draft was
    #   written, in the prototype's format.
    And Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" with
      | field                 | answer                          |
      | Motivo                | Formação                        |
      | Destino               | Lisboa                          |
      | Descrição             | Formação em Contratação Pública |
      | Partida               | 08/11/2026 07:30                |
      | Regresso              | 10/11/2026 19:40                |
      | Início do certificado | 08/11/2026                      |
      | Fim do certificado    | 09/11/2026                      |
      | Transporte            | Transportes públicos            |
      | NIF                   | 234 567 414                     |
      | IBAN                  | PT50 0035 0000 1234 5678 9016 3 |
    And with the files "bilhete_comboio.pdf" and "fatura_hotel.pdf"

  Rule: A request opens from the inbox in one click, and shows the data, the files, the path with the current step and the history
    # The receipts of the expenses are files of the request, as any other (UC15, #31).
    # The history section, closed by default with «Ver histórico», is shown as in the prototype;
    # its own rules (order, entries never change, who sees it) are UC25 (Bernardo).
    # Opening the request in one click from the inbox is checked by the browser journey below.
    # Decision with Pedro (2026-11-29): for someone who takes no part in the request, it does not
    # exist, as for an unknown reference (references are sequential).

    Scenario: The request shows its data and files
      When Rui Matos opens the request "AC-2026-0147"
      # The NIF and the IBAN are masked at a step the workflow does not mark (#109), as in the mockup
      Then he sees the answer "Lisboa" for "Destino" and "PT50 •••• 9016 3" for "IBAN"
      And he sees the files "bilhete_comboio.pdf" and "fatura_hotel.pdf"

    @browser
    Scenario: The NIF and the IBAN are masked on the screen too
      When Rui Matos reviews the request "AC-2026-0147"
      Then next to "NIF" he reads «••• ••• 414»
      And next to "IBAN" he reads «PT50 •••• 9016 3»

    Scenario: The request shows the path with the current step
      When Rui Matos opens the request "AC-2026-0147"
      Then he sees the path "Pedido", "Validação da chefia", "Verificação financeira", "Validação final" at "Validação da chefia"

    Scenario: The request shows its history
      When Rui Matos opens the request "AC-2026-0147"
      Then its history shows "Ana Ferreira, Técnica Superior, submeteu o pedido"

    Scenario: The reviewer can open a file of the request
      When Rui Matos opens the file "bilhete_comboio.pdf" of the request "AC-2026-0147"
      Then he gets the content Ana Ferreira attached

    Scenario: Someone who takes no part in the request cannot open it
      When Sofia Almeida opens the request "AC-2026-0147"
      Then for her there is no such request

    Scenario: Someone who takes no part in the request cannot open its files
      When Sofia Almeida opens the file "bilhete_comboio.pdf" of the request "AC-2026-0147"
      Then for her there is no such request

  Rule: On a resubmitted request, the reviewer sees what changed in the new version
    # The whole request is shown. A changed field is marked «Alterado» and shows «Antes: …»;
    # a new file is marked «Novo na versão 2». The correction is the one of the mockup.

    Background:
      Given Rui Matos took the request "AC-2026-0147" from his inbox
      And Rui Matos returned the request "AC-2026-0147" for "Preenchido incorretamente" with the message "Corrija a data de regresso e junte o certificado, por favor."
      And Ana Ferreira corrected "Regresso" to "09/11/2026 19:10", attached "certificado_presenca.pdf" in «Certificado de presença» and sent the request "AC-2026-0147" again

    Scenario: A changed field shows its previous answer
      When Rui Matos opens the request "AC-2026-0147"
      Then "Regresso" is marked as changed, with the answer of version 1, "10/11/2026 19:40", before it
      And "Destino" is not marked as changed

    Scenario: A new file is marked as new in this version
      When Rui Matos opens the request "AC-2026-0147"
      Then the file "certificado_presenca.pdf" is marked as new in version 2
      And the file "bilhete_comboio.pdf" is not

  # A review step can ask its reviewer questions of its own (UC04, #92/#93): at «Verificação
  # financeira», Carla works out the amount apart from the platform and records it in «Valor a
  # reembolsar» (#31). The answers follow the request form's rules (UC13), and a NIF or an IBAN is
  # kept encrypted, as the request's are (#91).
  # Decisions with Pedro (2026-12-13):
  #   - The questions are in «A sua decisão», above «Aprovar».
  #   - While the request goes on, only its reviewers see the answers; the requester sees them once
  #     the request is approved at the last step, and not if it is rejected.
  #   - What the reviewer types is kept as her draft until she approves: it is hers, not the task's,
  #     so whoever takes the task after her does not see it (checked by the Engine's tests, as no
  #     second person of Divisão Financeira is in the mockup). Returning or rejecting keeps it.
  #   - Undoing the approval turns its answers back into her draft.
  #   - When the request reaches the step again after a correction, the questions come with the
  #     answers and files of the last approval; the reviewer sees what the requester changed
  #     («Alterado») and decides whether to recalculate. A changed answer is not marked: the old one is in the history.
  #   - A «Ficheiros» question works on a review step too: the reviewer attaches files to it.
  #   - «Validação final» works the same when it has questions.
  Rule: The review screen shows the step's questions before «Aprovar», with the same fields as the request form

    Background:
      Given "Verificação financeira" of "Ajudas de custo" asks its reviewer "Valor a reembolsar", a number that is mandatory
      And Rui Matos approved the request "AC-2026-0147"

    @browser
    Scenario: The step's question is above «Aprovar»
      When Carla Dias reviews the request "AC-2026-0147"
      Then «A sua decisão» asks her "Valor a reembolsar", a number, above «Aprovar»

    @browser
    Scenario: A step with no questions asks none
      # «Validação da chefia» has no questions; Segunda Chefia reviews it, as Rui already approved
      # the request in this rule's Background.
      Given Rui Matos undid his approval
      And Rui Matos released the request "AC-2026-0147"
      When Segunda Chefia reviews the request "AC-2026-0147"
      Then «A sua decisão» asks her nothing before «Aprovar»

  Rule: Approving sends the answers, and a step with no questions is approved as before

    Background:
      Given "Verificação financeira" of "Ajudas de custo" asks its reviewer "Valor a reembolsar", a number that is mandatory
      And Rui Matos approved the request "AC-2026-0147"

    Scenario: Approving with the step's answers
      When Carla Dias approves it at "Verificação financeira", answering "Valor a reembolsar" with "86,40"
      Then the request is at "Validação final", in the inbox of Joana Pires

    # A step with no questions: «Approving moves the request to the next step and its group».

    Scenario: A «Ficheiros» question is answered by attaching a file
      # Not in the documentation: no review step has a «Ficheiros» question in the mockup or the
      # repository. «Mapa de cálculo» (mapa_calculo.pdf), the sheet where Carla shows how she worked
      # out «Valor a reembolsar», was chosen with Pedro in the verification session (2026-12-13).
      Given "Verificação financeira" of "Ajudas de custo" also asks its reviewer "Mapa de cálculo", files that are mandatory
      When Carla Dias attaches "mapa_calculo.pdf" in «Mapa de cálculo» and approves it at "Verificação financeira", answering "Valor a reembolsar" with "86,40"
      Then the request is at "Validação final", in the inbox of Joana Pires
      And Joana Pires sees the file "mapa_calculo.pdf" of «Verificação financeira»

    Scenario: The step reached again starts from the last approval's files too
      # «Mapa de cálculo» as in the scenario above (not in the documentation). That the files come
      # back with the answers was decided with Pedro (2026-12-13).
      Given "Verificação financeira" of "Ajudas de custo" also asks its reviewer "Mapa de cálculo", files that are mandatory
      And Carla Dias attached "mapa_calculo.pdf" in «Mapa de cálculo» and approved it at "Verificação financeira", answering "Valor a reembolsar" with "86,40"
      And Joana Pires took it at "Validação final"
      And Joana Pires returned the request "AC-2026-0147" for "Datas do certificado não coincidem" with the message "As datas do certificado não coincidem com as da deslocação."
      And Ana Ferreira corrected "Regresso" to "09/11/2026 19:10", attached "certificado_presenca.pdf" in «Certificado de presença» and sent the request "AC-2026-0147" again
      And Rui Matos approved the request "AC-2026-0147"
      When Carla Dias approves it at "Verificação financeira", answering "Valor a reembolsar" with "86,40"
      Then the request is at "Validação final", in the inbox of Joana Pires
      And Joana Pires sees the file "mapa_calculo.pdf" of «Verificação financeira»

  Rule: The answers are checked as the request's, and a mandatory one missing refuses the approval and names it

    Background:
      Given "Verificação financeira" of "Ajudas de custo" asks its reviewer "Valor a reembolsar", a number that is mandatory
      And Rui Matos approved the request "AC-2026-0147"

    Scenario: A mandatory answer missing
      When Carla Dias approves it at "Verificação financeira" with no answers
      Then she is told «Preencha «Valor a reembolsar».» next to "Valor a reembolsar"
      And the request is still at "Verificação financeira"

    Scenario: An answer of the wrong type
      When Carla Dias approves it at "Verificação financeira", answering "Valor a reembolsar" with "oitenta e seis"
      Then she is told ««Valor a reembolsar» tem de ser um número.» next to "Valor a reembolsar"
      And the request is still at "Verificação financeira"

  Rule: Returning and rejecting ask for no answers

    Background:
      Given "Verificação financeira" of "Ajudas de custo" asks its reviewer "Valor a reembolsar", a number that is mandatory
      And Rui Matos approved the request "AC-2026-0147"
      And Carla Dias took it at "Verificação financeira"

    Scenario: Returning with the question unanswered
      When Carla Dias returns the request "AC-2026-0147" for "Falta documento comprovativo" with the message "Junte o comprovativo que falta, por favor."
      Then the request is returned to Ana Ferreira

    Scenario: Rejecting with the question unanswered
      When Carla Dias rejects the request "AC-2026-0147" for "Despesa não elegível" with the message "A despesa não é elegível."
      Then the request is rejected

    Scenario: Her draft is still there when the request comes back
      Given Carla Dias typed "86,40" in "Valor a reembolsar"
      And Carla Dias returned the request "AC-2026-0147" for "Falta documento comprovativo" with the message "Junte o comprovativo que falta, por favor."
      And Ana Ferreira corrected "Regresso" to "09/11/2026 19:10", attached "certificado_presenca.pdf" in «Certificado de presença» and sent the request "AC-2026-0147" again
      And Rui Matos approved the request "AC-2026-0147"
      When Carla Dias opens the request "AC-2026-0147"
      Then "Valor a reembolsar" has "86,40", her draft

  Rule: Undoing the approval undoes its answers too

    Background:
      Given "Verificação financeira" of "Ajudas de custo" asks its reviewer "Valor a reembolsar", a number that is mandatory
      And Rui Matos approved the request "AC-2026-0147"
      And Carla Dias approved it at "Verificação financeira", answering "Valor a reembolsar" with "86,40"

    Scenario: The next step no longer sees the answers
      When Carla Dias undoes her approval
      Then the request has no answers of "Verificação financeira"

    Scenario: The answers come back as her draft
      When Carla Dias undoes her approval
      And she opens the request "AC-2026-0147"
      Then "Valor a reembolsar" has "86,40", her draft

  Rule: The steps after it see the answers in the request's details and history

    Background:
      Given "Verificação financeira" of "Ajudas de custo" asks its reviewer "Valor a reembolsar", a number that is mandatory
      And Rui Matos approved the request "AC-2026-0147"
      And Carla Dias approved it at "Verificação financeira", answering "Valor a reembolsar" with "86,40"

    Scenario: The next step's reviewer sees them in the details
      When Joana Pires opens the request "AC-2026-0147"
      Then she sees "Valor a reembolsar" "86,40" of «Verificação financeira», answered by Carla Dias, Técnica da Divisão Financeira

    Scenario: A reviewer of an earlier step sees them too
      When Rui Matos opens the request "AC-2026-0147"
      Then he sees "Valor a reembolsar" "86,40" of «Verificação financeira», answered by Carla Dias, Técnica da Divisão Financeira

    Scenario: The history shows them with the approval
      When Joana Pires opens the request "AC-2026-0147"
      Then its history shows "Carla Dias, Técnica da Divisão Financeira, aprovou o passo «Verificação financeira»", with "Valor a reembolsar: 86,40"

    Scenario: The requester does not see them while the request goes on
      When Ana Ferreira opens the request "AC-2026-0147"
      Then she does not see the answers of «Verificação financeira»

    Scenario: The requester does not see them once the request is rejected
      Given Joana Pires took it at "Validação final"
      And Joana Pires rejected the request "AC-2026-0147" for "Fora do prazo legal" with the message "Mensagem de rejeição"
      When Ana Ferreira opens the request "AC-2026-0147"
      Then she does not see the answers of «Verificação financeira»

    Scenario: The requester sees them once the request is approved at the last step
      Given Joana Pires approved it at "Validação final"
      When Ana Ferreira opens the request "AC-2026-0147"
      Then she sees "Valor a reembolsar" "86,40" of «Verificação financeira», answered by Carla Dias, Técnica da Divisão Financeira

    Scenario: The step reached again starts from the last approval's answers
      Given Joana Pires took it at "Validação final"
      And Joana Pires returned the request "AC-2026-0147" for "Datas do certificado não coincidem" with the message "As datas do certificado não coincidem com as da deslocação."
      And Ana Ferreira corrected "Regresso" to "09/11/2026 19:10", attached "certificado_presenca.pdf" in «Certificado de presença» and sent the request "AC-2026-0147" again
      And Rui Matos approved the request "AC-2026-0147"
      When Carla Dias opens the request "AC-2026-0147"
      Then "Valor a reembolsar" has "86,40", from her last approval
      And "Regresso" is marked as changed, with the answer of version 1, "10/11/2026 19:40", before it

  @browser
  Rule: Approve is the main button and comes last in its group
    # «Devolver para correção» and «Rejeitar o pedido» are UC18.

    Scenario: The decision buttons end with «Aprovar»
      When Rui Matos reviews the request "AC-2026-0147"
      Then his decision buttons are «Devolver para correção», «Rejeitar o pedido» and «Aprovar», with «Aprovar» as the main one

  @browser
  Rule: Approving takes 2 clicks from the inbox, with no confirmation dialog

    Scenario: Approving from the inbox
      When Rui Matos approves the request "AC-2026-0147" from his inbox
      Then it took him 2 clicks, with no confirmation asked

  Rule: Approving sends the request to the next step and its group, and the reviewer returns to the inbox
    # A step is handled by a group of the organization, as defiro keeps them (UC01, UC05), and its
    # members are the candidates. «Chefias da unidade do requerente» means the members of «Chefias»
    # in the requester's unit.
    # The candidates are chosen when the task is created (UC13), and the requester is never one of
    # them: nobody decides their own request (CPA art. 69).
    # Returning to the inbox is checked by the browser journey below.

    Scenario Outline: Every candidate of the step, and only they, have the task in their inbox
      When <person> looks at the inbox
      Then the request "AC-2026-0147" is <shown>

      Examples:
        | person         | shown     |
        | Rui Matos      | there     |
        | Segunda Chefia | there     |
        | Carla Dias     | not there |

    Scenario Outline: Nobody is a candidate of their own request
      Given Rui Matos submitted the request "AC-2026-0148" for "Ajudas de custo" with
        | field   | answer |
        | Destino | Porto  |
      When <person> looks at the inbox
      Then the request "AC-2026-0148" is <shown>

      Examples:
        | person         | shown     |
        | Rui Matos      | not there |
        | Segunda Chefia | there     |

    Scenario: Approving moves the request to the next step and its group
      When Rui Matos approves the request "AC-2026-0147"
      Then the request is at "Verificação financeira", in the inbox of Carla Dias
      And it is no longer in the inbox of Rui Matos or Segunda Chefia

    Scenario: A step nobody can handle is not reached, and the attempt is logged
      # Decision with Pedro (2026-11-29): as UC13 does when a step fails, the decision changes
      # nothing and the history keeps the attempt. The case is solved outside Defiro, with a superior.
      Given Rui Matos approved the request "AC-2026-0147"
      And nobody in the organization belongs to "RH · Formação" any more
      When Carla Dias approves it at "Verificação financeira"
      Then she is told «Não é possível passar ao passo «Validação final»: ninguém o pode tratar (RH · Formação). Comunique o caso a um superior.»
      And the request is still at "Verificação financeira"
      And the newest entry of its history is "Carla Dias, Técnica da Divisão Financeira, não conseguiu passar o pedido ao passo «Validação final»: ninguém o pode tratar (RH · Formação)", with the date and time of the attempt

    Scenario: Only a candidate of the step can approve
      When Carla Dias approves the request "AC-2026-0147"
      Then she is not allowed to
      And the request is still at "Validação da chefia"

    # Two candidates acting at the same time: the server lets only the first decide, and tells the
    # other «Este pedido já foi tratado por <nome>, <cargo>.» (DecisionsIT). With the task taken
    # first (the rule below), a candidate meets that only in a race.

  Rule: A candidate takes the task with «Rever», and the other candidates see who is reviewing it
    # Decision with Pedro (2026-11-22, UC19 session): taking the task reserves it, so two candidates
    # never review the same request, nor write notes on it, at once. Approving needs the task taken.
    # «Rever» in the inbox takes it and opens the request; «Libertar a tarefa» gives it back.

    Scenario: Taking the task marks it for the other candidates
      When Rui Matos takes the request "AC-2026-0147" from his inbox
      Then the request is in the inbox of Segunda Chefia, marked «Em revisão por Rui Matos, Chefe de Divisão»

    Scenario: The first to take the task wins
      Given Segunda Chefia took the request "AC-2026-0147" from her inbox
      When Rui Matos takes the request "AC-2026-0147" from his inbox
      Then he sees «Em revisão por Segunda Chefia, Chefe de Divisão.», with no decision

    Scenario: Another candidate can only look at a request someone took
      Given Rui Matos took the request "AC-2026-0147" from his inbox
      When Segunda Chefia approves the request "AC-2026-0147"
      Then she is not allowed to
      And the request is still at "Validação da chefia"

    Scenario: Releasing the task gives it back to every candidate
      Given Rui Matos took the request "AC-2026-0147" from his inbox
      When he releases the task
      Then the request is in the inbox of Segunda Chefia, to review

    Scenario: Taking and releasing the task are logged in the history
      Given Rui Matos took the request "AC-2026-0147" from his inbox
      When he releases the task
      Then the newest entries of its history, with the date and time of the release, are
        | entry                                                                |
        | Rui Matos, Chefe de Divisão, libertou a tarefa «Validação da chefia» |
        | Rui Matos, Chefe de Divisão, aceitou a tarefa «Validação da chefia»  |

    @browser
    Scenario: A request someone took opens to look only
      Given Rui Matos took the request "AC-2026-0147" from his inbox
      When Segunda Chefia chooses «Ver» on it in her inbox
      Then her screen shows «Em revisão por Rui Matos, Chefe de Divisão.», with no decision

  Rule: The notice «Pedido aprovado» appears with «Desfazer», which reverses the decision, and stays until it is closed
    # Decision with Pedro (2026-11-22, 2026-11-29): an approval can be undone until the next step is
    # decided, even if one of its candidates took it. The next step's task is withdrawn, with any notes
    # on it, and its candidates wait until the reviewer decides again: an approval then opens a new
    # task. Once the next step was decided, the server refuses, and the case is solved outside Defiro,
    # with a superior. Undoing is logged; nothing is erased from the history.

    Scenario: Undoing before the next step is acted on
      Given Rui Matos approved the request "AC-2026-0147"
      When he undoes his approval
      Then the request is back at "Validação da chefia", in the inbox of Rui Matos
      And the request is in the inbox of Segunda Chefia, marked «Em revisão por Rui Matos, Chefe de Divisão»
      And it is no longer in the inbox of Carla Dias

    Scenario: Undoing while the next step is taken, not decided
      Given Rui Matos approved the request "AC-2026-0147"
      And Carla Dias took it at "Verificação financeira"
      When Rui Matos undoes his approval
      Then the request is back at "Validação da chefia", in the inbox of Rui Matos
      And it is no longer in the inbox of Carla Dias

    Scenario: The next step's reviewer waits while the approval is undone
      Given Rui Matos approved the request "AC-2026-0147"
      And Carla Dias took it at "Verificação financeira"
      And Rui Matos undid his approval
      When Carla Dias approves it at "Verificação financeira"
      Then she is told «Aguarde um momento, Rui Matos, Chefe de Divisão, está a alterar o passo anterior.»

    @browser
    Scenario: Reopening the request while the approval is undone
      Given Rui Matos approved the request "AC-2026-0147"
      And Carla Dias took it at "Verificação financeira"
      And Rui Matos undid his approval
      When Carla Dias opens the request "AC-2026-0147" in her browser
      Then her screen shows «Aguarde um momento, Rui Matos, Chefe de Divisão, está a alterar o passo anterior.», with no decision

    Scenario: Undoing is refused once the next step was decided
      Given Rui Matos approved the request "AC-2026-0147"
      And Carla Dias approved it at "Verificação financeira"
      When Rui Matos undoes his approval
      Then he is told «Já não é possível desfazer: o pedido já foi tratado no passo «Verificação financeira». Comunique o caso a um superior.»
      And the request is still at "Validação final"

    Scenario: Only the reviewer who approved can undo
      # Segunda Chefia could have approved it too, as a candidate of the step, but she did not.
      Given Rui Matos approved the request "AC-2026-0147"
      When Segunda Chefia undoes his approval
      Then she is not allowed to

    Scenario: Undoing is logged in the history
      Given Rui Matos approved the request "AC-2026-0147"
      When he undoes his approval
      Then the newest entry of its history is "Rui Matos, Chefe de Divisão, desfez a aprovação do passo «Validação da chefia»", with the date and time of the undoing
      And its history still shows "Rui Matos, Chefe de Divisão, aprovou o passo «Validação da chefia»"

    @browser
    Scenario: The notice offers «Desfazer» and stays until it is closed
      Given Rui Matos approved the request "AC-2026-0147" from his inbox
      When 10 seconds go by
      Then his inbox still shows the notice «Pedido aprovado» with «Desfazer»

    @browser
    Scenario: «Desfazer» goes back to the request
      Given Rui Matos approved the request "AC-2026-0147" from his inbox
      When he chooses «Desfazer»
      Then he is reviewing the request "AC-2026-0147" again, with the notice «Aprovação desfeita»

  Rule: The approval is logged in the history with the reviewer's name, job title, date and time

    Scenario: Approving adds two entries to the history
      When Rui Matos approves the request "AC-2026-0147"
      Then the newest entries of its history, with the date and time of the approval, are
        | entry                                                              |
        | Passou ao passo «Verificação financeira», com Divisão Financeira   |
        | Rui Matos, Chefe de Divisão, aprovou o passo «Validação da chefia» |

  # The browser journey of UC17 in the QA Strategy, with the return and correction of the mockup.
  @browser
  Rule: Journey: Rui returns with a note, Ana corrects, Rui approves

    Scenario: A returned request comes back corrected and is approved
      Given Rui Matos returned the request "AC-2026-0147" for "Preenchido incorretamente", with the note "Falta o certificado de presença com o carimbo da entidade formadora." on "Início do certificado"
      And Ana Ferreira corrected "Regresso" to "09/11/2026 19:10", attached "certificado_presenca.pdf" in «Certificado de presença» and sent the request "AC-2026-0147" again
      When Rui Matos approves the request "AC-2026-0147" from his inbox, after seeing what changed
      Then he is back on his inbox with the notice «Pedido aprovado»
      And the request is at "Verificação financeira"
