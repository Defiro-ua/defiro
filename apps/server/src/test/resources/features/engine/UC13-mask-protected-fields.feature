# The examples come from issue #109, the legal requirements (§3.2: besides the requester, only
# «Verificação financeira» sees the NIF and the IBAN in full; the manager sees them masked, as in the
# mockup of the review screen) and UC17's feature (people, path and request).
#
# The Workflow Manager marks the steps that see them in full with «Vê o NIF e o IBAN por inteiro»
# (UC05, #106). They are stored encrypted (#91); the Engine masks them when it gives them back.
#
# Confirmed by Candeias on #111 (2026-12-14):
#   - A masked NIF keeps its last 3 digits, «••• ••• 414», as #109 proposes. The mockup (MS2, slide
#     26) shows its first digit too, «2•• ••• 418».
#   - The step a person handles now says what they see. Once the request is with somebody else, they
#     see what their own step saw: Finance may have to pay after the request is closed.
#   - A step not marked may ask its reviewer for a NIF or an IBAN of its own. They see it in full in
#     their own draft, but the step does not start from the one of its last approval. The requester
#     sees it masked, once the request is closed: it is not theirs.
@UC13
Feature: Mask the NIF and the IBAN on the steps not marked to see them
  As a person who makes a request,
  I want my NIF and my IBAN shown in full only to the steps that need them,
  so that a reviewer who only decides whether the request makes sense doesn't see my financial data.

  Background:
    Given these people work in the organization
      | name         | unit                        | job title                     | manager      | groups                                                       |
      | Rui Matos    | Divisão de Obras Municipais | Chefe de Divisão              | Helena Costa | Todos os trabalhadores, Chefias, Divisão de Obras Municipais |
      | Ana Ferreira | Divisão de Obras Municipais | Técnica Superior              | Rui Matos    | Todos os trabalhadores, Divisão de Obras Municipais          |
      | Carla Dias   | Divisão Financeira          | Técnica da Divisão Financeira | Rui Matos    | Todos os trabalhadores, Divisão Financeira                   |
      | Joana Pires  | Recursos Humanos            | Técnica de Recursos Humanos   | Rui Matos    | Todos os trabalhadores, RH · Formação                        |
    And the workflow "Ajudas de custo" has the path
      | step                   | handled by                       | reasons to return         | sees the NIF and the IBAN in full |
      | Pedido                 | Todos os trabalhadores           |                           |                                   |
      | Validação da chefia    | Chefias da unidade do requerente | Preenchido incorretamente |                                   |
      | Verificação financeira | Divisão Financeira               | Preenchido incorretamente | yes                               |
      | Validação final        | RH · Formação                    | Preenchido incorretamente |                                   |
    And Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" with
      | field                 | answer                          |
      | Motivo                | Formação                        |
      | Destino               | Lisboa                          |
      | Partida               | 08/11/2026 07:30                |
      | Regresso              | 10/11/2026 19:40                |
      | Início do certificado | 08/11/2026                      |
      | Fim do certificado    | 09/11/2026                      |
      | Transporte            | Transportes públicos            |
      | NIF                   | 234 567 414                     |
      | IBAN                  | PT50 0035 0000 1234 5678 9016 3 |

  Rule: Who handles a step not marked sees the NIF and the IBAN masked

    Scenario: The manager sees only how they end
      When Rui Matos opens the request "AC-2026-0147"
      Then he sees the answer "••• ••• 414" for "NIF" and "PT50 •••• 9016 3" for "IBAN"

    Scenario: They stay masked for the manager once the request goes on
      Given Rui Matos approved the request "AC-2026-0147"
      When Rui Matos opens the request "AC-2026-0147"
      Then he sees the answer "••• ••• 414" for "NIF" and "PT50 •••• 9016 3" for "IBAN"

  Rule: Who handles a marked step sees them in full

    Scenario: Finance sees them to check the request
      Given Rui Matos approved the request "AC-2026-0147"
      When Carla Dias opens the request "AC-2026-0147"
      Then she sees the answer "234 567 414" for "NIF" and "PT50 0035 0000 1234 5678 9016 3" for "IBAN"

    Scenario: Finance still sees them once the request is closed, to pay it
      Given Rui Matos approved the request "AC-2026-0147"
      And Carla Dias approved it at "Verificação financeira"
      And Joana Pires approved it at "Validação final"
      When Carla Dias opens the request "AC-2026-0147"
      Then she sees the answer "234 567 414" for "NIF" and "PT50 0035 0000 1234 5678 9016 3" for "IBAN"

  Rule: The requester always sees their own in full

    Scenario: The requester opens her request
      When Ana Ferreira opens the request "AC-2026-0147"
      Then she sees the answer "234 567 414" for "NIF" and "PT50 0035 0000 1234 5678 9016 3" for "IBAN"

    Scenario: The requester corrects a returned request
      Given Rui Matos took the request "AC-2026-0147" from his inbox
      And Rui Matos returned the request "AC-2026-0147" for "Preenchido incorretamente" with the message "Corrija a data de regresso, por favor."
      When Ana Ferreira opens the request "AC-2026-0147" to correct it
      Then it has "NIF" "234 567 414" and "IBAN" "PT50 0035 0000 1234 5678 9016 3"

  Rule: The server masks them, so the full values never reach the browser of who may not see them

    Scenario: The full values are nowhere in what the manager's browser gets
      When Rui Matos opens the request "AC-2026-0147"
      Then nothing the server sent him has "234567414" or "PT50003500001234567890163"

  Rule: They are masked wherever the Engine gives answers back

    Scenario: The answer before a correction
      # PT50 0035 0000 1000 0024 9016 3 ends as the first one: what changed does not show, but that it
      # changed does
      Given Rui Matos took the request "AC-2026-0147" from his inbox
      And Rui Matos returned the request "AC-2026-0147" for "Preenchido incorretamente" with the message "Confirme o IBAN, por favor."
      And Ana Ferreira corrected "IBAN" to "PT50 0035 0000 1000 0024 9016 3", attached "certificado_presenca.pdf" in «Certificado de presença» and sent the request "AC-2026-0147" again
      When Rui Matos opens the request "AC-2026-0147"
      Then "IBAN" is marked as changed, with the answer of version 1, "PT50 •••• 9016 3", before it
      And "NIF" is not marked as changed
      And nothing the server sent him has "PT50003500001234567890163" or "PT50003500001000002490163"

    # Not in the documents: there, no review step asks its reviewer for an IBAN. «Conta a debitar», the
    # organization's account the payment leaves from, is an example made for these scenarios.
    Scenario: An IBAN a reviewer gave at a step
      Given "Verificação financeira" of "Ajudas de custo" asks its reviewer "Conta a debitar", an IBAN that is mandatory
      And Rui Matos approved the request "AC-2026-0147"
      And Carla Dias approved it at "Verificação financeira", answering "Conta a debitar" with "PT50 0035 0000 1000 0024 9016 3"
      When Joana Pires opens the request "AC-2026-0147"
      Then she sees "Conta a debitar" "PT50 •••• 9016 3" of «Verificação financeira», answered by Carla Dias, Técnica da Divisão Financeira

    Scenario: The requester sees in full only their own
      Given "Verificação financeira" of "Ajudas de custo" asks its reviewer "Conta a debitar", an IBAN that is mandatory
      And Rui Matos approved the request "AC-2026-0147"
      And Carla Dias approved it at "Verificação financeira", answering "Conta a debitar" with "PT50 0035 0000 1000 0024 9016 3"
      And Joana Pires approved it at "Validação final"
      When Ana Ferreira opens the request "AC-2026-0147"
      Then she sees "Conta a debitar" "PT50 •••• 9016 3" of «Verificação financeira», answered by Carla Dias, Técnica da Divisão Financeira
      And she sees the answer "234 567 414" for "NIF" and "PT50 0035 0000 1234 5678 9016 3" for "IBAN"

    Scenario: A step not marked, reached again, asks for its IBAN again
      Given "Validação da chefia" of "Ajudas de custo" asks its reviewer "Conta a debitar", an IBAN that is mandatory
      And Rui Matos approved it at "Validação da chefia", answering "Conta a debitar" with "PT50 0035 0000 1000 0024 9016 3"
      And Carla Dias took it at "Verificação financeira"
      And Carla Dias returned the request "AC-2026-0147" for "Preenchido incorretamente" with the message "Corrija a data de regresso, por favor."
      And Ana Ferreira corrected "Regresso" to "09/11/2026 19:10", attached "certificado_presenca.pdf" in «Certificado de presença» and sent the request "AC-2026-0147" again
      When Rui Matos opens the request "AC-2026-0147"
      Then "Conta a debitar" is empty, for him to type again
      And he sees "Conta a debitar" "PT50 •••• 9016 3" of «Validação da chefia», answered by Rui Matos, Chefe de Divisão
