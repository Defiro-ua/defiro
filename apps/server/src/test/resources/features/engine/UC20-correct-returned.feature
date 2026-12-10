# Draft for team review: the examples come from the acceptance criteria of issue #32, the web
# prototype (prototype/frontend: the «Corrigir pedido» task of InboxPage, and RequestFormPage when
# it corrects a request) and the request, people and return of UC18's feature, so the stories tell
# the same example. No Example Mapping was run yet.
#
# Decided on #65 (docs/uc13-engine-handoff.md):
#   - The answers are versions that never change: each resubmission is the next version (decision 1).
#   - A return gives the requester no task: their returned requests are found by their state
#     (answered on #65, point 2).
#
# Proposed for UC20 (2026-12-10), to confirm with the team:
#   - The requester's returned requests are listed on their own (GET /api/engine/returned), and the
#     inbox (UC27, Daniel) shows them as «Corrigir pedido» among its tasks, as the prototype does.
#   - The files of the last version go with the next one; the requester can attach more.
#
# Open questions:
#   - (Daniel) The inbox of UC27 shows the returned requests: as proposed above, or another way?
#   - Removing a file of a version already submitted, while correcting, is not possible yet.
#   - The prototype sends a corrected request back to the step that returned it; #32 says it starts
#     again from the first step, which these scenarios follow.
#
# @wip on each scenario whose steps do not exist yet.
@UC20
Feature: Correct a returned document
  As a Requester,
  I want to fix only what the reviewer pointed out and send the request again,
  so that I don't have to start over.

  # People, path and request: as in UC18, with a NIF and an IBAN whose check digits are right
  Background:
    Given the organization's Entra ID has these accounts
      | name           | unit                        | job title                     | manager      | groups                                                       |
      | Ana Ferreira   | Divisão de Obras Municipais | Técnica Superior              | Rui Matos    | Todos os trabalhadores, Divisão de Obras Municipais          |
      | Rui Matos      | Divisão de Obras Municipais | Chefe de Divisão              | Helena Costa | Todos os trabalhadores, Chefias, Divisão de Obras Municipais |
      | Segunda Chefia | Divisão de Obras Municipais | Chefe de Divisão              | Helena Costa | Todos os trabalhadores, Chefias, Divisão de Obras Municipais |
      | Carla Dias     | Divisão Financeira          | Técnica da Divisão Financeira | Rui Matos    | Todos os trabalhadores, Divisão Financeira                   |
    And the workflow "Ajudas de custo" has the path
      | step                   | handled by                       | reasons to return                                       | reasons to reject                              |
      | Pedido                 | Todos os trabalhadores           |                                                         |                                                |
      | Validação da chefia    | Chefias da unidade do requerente | Preenchido incorretamente; Falta documento comprovativo | Deslocação não autorizada; Fora do prazo legal |
      | Verificação financeira | Divisão Financeira               | Preenchido incorretamente; Falta documento comprovativo | Despesa não elegível                           |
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
    And Rui Matos took the request "AC-2026-0147" from his inbox
    And Rui Matos left the note "O regresso foi a 9 de novembro, como diz o bilhete." on "Regresso"
    And Rui Matos returned the request "AC-2026-0147" for "Preenchido incorretamente" with the message "Corrija a data de regresso e junte o certificado, por favor."

  Rule: A returned request appears in the requester's inbox, marked as returned and showing the reasons

    Scenario: The returned request waits for its requester, with why it came back
      When Ana Ferreira looks at what she has to correct
      Then she has "AC-2026-0147" to correct, returned by "Rui Matos, Chefe de Divisão" for "Preenchido incorretamente"

    Scenario: Nobody else has it to correct
      When Carla Dias looks at what she has to correct
      Then she has nothing to correct

    @browser @wip
    Scenario: The inbox shows it as a request to correct
      When Ana Ferreira opens her inbox
      Then she sees «Corrigir pedido · Ajudas de custo», «Devolvido para correção», with «Preenchido incorretamente»

  Rule: It opens on the summary screen, with the parts to correct highlighted

    @browser @wip
    Scenario: The request opens on its summary
      When Ana Ferreira opens "AC-2026-0147" from her inbox
      Then she sees the summary of the request, with «Regresso» marked to correct

  Rule: Each reviewer note sits next to its field, with «Ir para o campo»

    Scenario: The notes of the return come with the request to correct
      When Ana Ferreira opens the request "AC-2026-0147" to correct it
      Then it has the note "O regresso foi a 9 de novembro, como diz o bilhete." on "Regresso", from "Rui Matos, Chefe de Divisão"

    @browser @wip
    Scenario: «Ir para o campo» goes to the field of the note
      When Ana Ferreira chooses «Ir para o campo» on the note on «Regresso»
      Then she is at the question «Regresso», with the note beside it

  Rule: The answers already given are kept, and the same checks as UC13 apply

    Scenario: The request to correct has the answers already given
      When Ana Ferreira opens the request "AC-2026-0147" to correct it
      Then it has "Destino" "Lisboa" and "Regresso" "10/11/2026 19:40"

    Scenario: A correction is checked as the request was
      When Ana Ferreira corrects "Regresso" to "07/11/2026 19:10", attaches "certificado_presenca.pdf" in «Certificado de presença» and sends the request "AC-2026-0147" again
      Then the correction is refused with "Regresso": "O regresso tem de ser depois da partida."
      And she still has "AC-2026-0147" to correct

  Rule: Resubmitting creates a new version of the request and shows the notice «Pedido reenviado»

    Scenario: Sending it again makes version 2
      When Ana Ferreira corrects "Regresso" to "09/11/2026 19:10", attaches "certificado_presenca.pdf" in «Certificado de presença» and sends the request "AC-2026-0147" again
      Then the request is at version 2
      And she has nothing to correct

    @browser @wip
    Scenario: The notice after sending it again
      When Ana Ferreira sends the corrected request "AC-2026-0147" again on her screen
      Then she sees the notice «Pedido reenviado»

  Rule: The procedure starts again from the first step. The reviewer sees what changed in the new version (UC17)

    Scenario: The request starts again from the first review step
      When Ana Ferreira corrects "Regresso" to "09/11/2026 19:10", attaches "certificado_presenca.pdf" in «Certificado de presença» and sends the request "AC-2026-0147" again
      Then the request is at "Validação da chefia", in the inbox of Rui Matos

    Scenario: The reviewer sees what changed
      Given Ana Ferreira corrected "Regresso" to "09/11/2026 19:10", attached "certificado_presenca.pdf" in «Certificado de presença» and sent the request "AC-2026-0147" again
      When Rui Matos opens the request "AC-2026-0147"
      Then "Regresso" is marked as changed, with the answer of version 1, "10/11/2026 19:40", before it
      And "Destino" is not marked as changed
