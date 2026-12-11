# Draft for team review: the examples come from the acceptance criteria of issue #30, the web
# prototype (prototype/frontend: NewRequestPage, RequestFormPage and the messages of domain/trip.ts)
# and the people, path and request of the UC17 draft (feature/UC17-approve-document), so that both
# stories tell the same example. No Example Mapping was run yet.
#
# Decided for UC13:
#   - defiro keeps its people, groups and units; the identity provider only says who signs in (UC01).
#   - «Chefias da unidade do requerente» are the people in «Chefias» who work in the requester's unit,
#     as the review stories choose them (docs/uc13-engine-handoff.md, decision 9).
#   - Nobody gets a task on their own request (CPA art. 69).
#   - The reference is the workflow's code, the year and a counter per workflow that restarts every
#     year: AC-2026-0147. It is given when the request is started, so a request that is never
#     submitted keeps its number and the numbering can have gaps.
#
# Proposed for UC13 (2026-12-02), to confirm with the team:
#   - Until the Designer asks for it, a workflow's code is the initials of its name without the
#     small words: «Ajudas de custo» is AC.
#   - «Sair» leaves without keeping what was typed; the request it started keeps its number.
#   - NIF and IBAN are their own answer types, checked for their format and their check digits, as
#     the pending alterations ask (§4, task 06: «o sistema os verifica»). The NIF and the IBAN of the
#     UC17 draft fail that check, so this file has 234 567 414 and PT50 0035 0000 1234 5678 9016 3,
#     which pass it.
#   - The short privacy notice (pending alterations §2.4) goes on the form, though #30 does not list
#     it.
#
# Open questions:
#   - (Candeias) The eight screens of «Ajudas de custo» and its NIF, IBAN, expenses and certificate
#     have no answer type in the form fields of UC04 yet, and nothing groups fields into screens.
#   - (Candeias) The workflow's code (AC) is not in the specification yet: the Designer would ask it.
#
# @wip on each scenario that cannot run yet. The @browser ones that name the screens of «Ajudas de
# custo» («Datas», «Deslocação», «Passo 1 de 8») wait for its form model: until then the form asks
# one question per screen. The certificate's red warning also needs it, to know which dates are
# the certificate's and which the trip's.
@UC13
Feature: Start a procedure
  As a Requester,
  I want to fill in a request a few questions at a time,
  so that I submit it complete and correct without feeling overwhelmed.

  # People: as in the UC17 draft. Segunda Chefia is UC17's placeholder for a second head of Ana's unit.
  Background:
    Given these people work in the organization
      | name           | unit                        | job title                     | manager      | groups                                                       |
      | Rui Matos      | Divisão de Obras Municipais | Chefe de Divisão              | Helena Costa | Todos os trabalhadores, Chefias, Divisão de Obras Municipais |
      | Segunda Chefia | Divisão de Obras Municipais | Chefe de Divisão              | Helena Costa | Todos os trabalhadores, Chefias, Divisão de Obras Municipais |
      | Ana Ferreira   | Divisão de Obras Municipais | Técnica Superior              | Rui Matos    | Todos os trabalhadores, Divisão de Obras Municipais          |
      | Carla Dias     | Divisão Financeira          | Técnica da Divisão Financeira | Rui Matos    | Todos os trabalhadores, Divisão Financeira                   |
    And the workflow "Ajudas de custo", with the code "AC", has the path
      | step                   | handled by                       |
      | Pedido                 | Todos os trabalhadores           |
      | Validação da chefia    | Chefias da unidade do requerente |
      | Verificação financeira | Divisão Financeira               |
      | Validação final        | RH · Formação                    |

  # UC05's scenario «Only the people who can request see the workflow in «Novo pedido»» runs on
  # this rule too.
  Rule: «Novo pedido» only lists the workflows the user is allowed to start

    Scenario: Each person sees the workflows they may start
      Given the workflow "Requisição de material" can only be requested by "Divisão Financeira"
      When Ana Ferreira opens «Novo pedido»
      Then she sees "Ajudas de custo"
      And she does not see "Requisição de material"

    Scenario: A workflow cannot be started by someone who may not start it
      Given the workflow "Requisição de material" can only be requested by "Divisão Financeira"
      When Ana Ferreira starts a request for "Requisição de material"
      Then she is not allowed to

  @browser @wip
  Rule: The form is a sequence of screens with «Passo X de N» and a progress bar

    Scenario: The travel allowance takes eight steps
      When Ana Ferreira starts a request for "Ajudas de custo"
      Then she sees «Passo 1 de 8: Os seus dados» and a progress bar
      And the steps are "Os seus dados", "Deslocação", "Datas", "Certificado de presença", "Transporte", "Despesas", "Outros documentos" and "Rever e submeter"

  Rule: Name, unit and manager are pre-filled from the profile

    Scenario: The request starts with the requester's profile
      When Ana Ferreira starts a request for "Ajudas de custo"
      Then the request has "Nome" "Ana Ferreira", "Unidade orgânica" "Divisão de Obras Municipais" and "Chefia direta" "Rui Matos"

    Scenario: The profile in a request cannot be changed
      When Ana Ferreira submits a request for "Ajudas de custo" with "Nome" "Outra Pessoa"
      Then the request keeps "Nome" "Ana Ferreira"

  # NIF and IBAN are protected fields (legal requirements §3.2, §7.2): kept encrypted, and shown in
  # full only at the steps the workflow marks.
  Rule: NIF and IBAN are typed, checked, and grouped as they are typed

    Scenario Outline: A NIF or an IBAN that is not right is pointed out
      When Ana Ferreira gives the <field> "<value>"
      Then she is told next to "<field>": "<message>"

      Examples:
        | field | value                     | message                                               |
        | NIF   |                           | Indique o NIF.                                        |
        | NIF   | 12345678                  | O NIF tem 9 algarismos.                               |
        | NIF   | 234567418                 | O NIF não é válido. Confirme os algarismos.           |
        | IBAN  |                           | Indique o IBAN.                                       |
        | IBAN  | PT5000350000123456789015  | O IBAN português começa por PT50 e tem 25 caracteres. |
        | IBAN  | ES50003500001234567890154 | O IBAN português começa por PT50 e tem 25 caracteres. |
        | IBAN  | PT50003500001234567890154 | O IBAN não é válido. Confirme os algarismos.          |

    @browser
    Scenario: The NIF and the IBAN are grouped as they are typed
      When Ana Ferreira types the NIF "234567414" and the IBAN "pt50003500001234567890163"
      Then the NIF reads "234 567 414"
      And the IBAN reads "PT50 0035 0000 1234 5678 9016 3"

  # Duarte's @wip rule of UC04 («optional fields say (opcional)…») runs with this rule.
  @browser @wip
  Rule: Mandatory fields have an asterisk, and so does every field another one depends on; optional fields say «(opcional)»

    Scenario: Which fields must be answered
      When Ana Ferreira starts a request for "Ajudas de custo"
      Then "NIF" and "IBAN" have an asterisk
      And "Partida", which "Regresso" depends on, has an asterisk
      And the steps "Despesas" and "Outros documentos" say «(opcional)»

  Rule: «Continuar» only moves on when the step is correct

    @browser @wip
    Scenario: A step with a mistake does not move on
      Given Ana Ferreira is on the step «Datas» without "Partida"
      When she chooses «Continuar»
      Then she stays on «Datas» and reads "Para continuar, corrija o campo assinalado."
      And next to "Partida" she reads "Indique a data e a hora de partida."
      And the focus is on "Partida"

    @browser @wip
    Scenario: Enter also continues
      Given Ana Ferreira answered the step «Datas»
      When she presses Enter
      Then she is on the step «Certificado de presença»

    Scenario: A request with a mistake is not submitted
      When Ana Ferreira submits a request for "Ajudas de custo" without "Partida"
      Then it is refused with "Partida": "Indique a data e a hora de partida."
      And the request is not submitted

  Rule: Dates are written as dd/mm/aaaa and times as hh:mm, and a return before the departure is flagged straight away

    Scenario: The return comes before the departure
      When Ana Ferreira gives "Partida" "10/11/2026 19:40" and "Regresso" "08/11/2026 07:30"
      Then she is told next to "Regresso": "O regresso tem de ser depois da partida."

    Scenario: A date that does not exist
      When Ana Ferreira gives "Partida" "31/02/2026 07:30"
      Then she is told next to "Partida": "A data de partida não é possível."

    @browser @wip
    Scenario: How dates and times are written
      When Ana Ferreira is on the step «Datas»
      Then "Partida" and "Regresso" each take a date as dd/mm/aaaa, with a calendar button, and a time as hh:mm
      And a "Regresso" before the "Partida" is flagged as soon as she leaves the field, before «Continuar»

  # Final validation is UC22 (Bernardo): its final checks work out the mismatch from the answers, so
  # UC13 stores no flag. The second scenario runs once UC22 is merged.
  Rule: If the certificate dates do not match the trip, a red warning appears, the user can still continue, and the request is flagged at final validation

    @browser @wip
    Scenario: The certificate does not cover the whole trip
      Given Ana Ferreira gave "Partida" "08/11/2026 07:30" and "Regresso" "10/11/2026 19:40"
      When she gives the certificate dates "08/11/2026" to "09/11/2026"
      Then she sees the red warning "As datas não coincidem com a deslocação."
      And she can still continue

    @wip
    Scenario: The request is flagged for final validation
      When Ana Ferreira submits a request for "Ajudas de custo" with "Partida" "08/11/2026 07:30", "Regresso" "10/11/2026 19:40" and the certificate dates "08/11/2026" to "09/11/2026"
      Then the request is submitted
      And at «Validação final» it shows "As datas do certificado não coincidem com a deslocação."

  @browser @wip
  Rule: «Anterior» goes back without losing answers, and «Sair» leaves the form

    Scenario: Going back keeps the answers
      Given Ana Ferreira answered "Destino" "Lisboa" on the step «Deslocação» and moved on to «Datas»
      When she chooses «Anterior»
      Then she is on «Deslocação» and "Destino" still reads "Lisboa"

    Scenario: Leaving the form
      Given Ana Ferreira is on the step «Datas»
      When she chooses «Sair»
      Then she is back on «Novo pedido» and nothing was submitted

  @browser @wip
  Rule: The last screen sums up every answer, with «Alterar» for each part

    Scenario: Changing a part from the summary
      Given Ana Ferreira answered every step and is on «Rever e submeter»
      When she chooses «Alterar» on "Datas"
      Then she is on «Datas», with the button «Guardar e voltar à revisão»

  Rule: Submitting shows «Pedido submetido» with the reference, and the request goes to the first step's group

    Scenario: The reference counts the workflow's requests of the year
      Given 146 requests for "Ajudas de custo" were started in 2026
      When Ana Ferreira starts a request for "Ajudas de custo" on 22/11/2026
      Then the request gets the reference "AC-2026-0147"

    Scenario: A request that is never submitted keeps its number
      Given Ana Ferreira started the request "AC-2026-0147" and left it without submitting
      When Carla Dias starts a request for "Ajudas de custo" on 22/11/2026
      Then the request gets the reference "AC-2026-0148"

    Scenario: The counter starts again each year
      Given the last request for "Ajudas de custo" started in 2026 was "AC-2026-0147"
      When Ana Ferreira starts a request for "Ajudas de custo" on 04/01/2027
      Then the request gets the reference "AC-2027-0001"

    Scenario: The request reaches the «Chefias» of the requester's unit
      When Ana Ferreira submits a request for "Ajudas de custo"
      Then a task for «Validação da chefia» reaches Rui Matos and Segunda Chefia
      And the history shows that Ana Ferreira, Técnica Superior, submitted it

    Scenario: Nobody reviews their own request
      When Rui Matos submits a request for "Ajudas de custo"
      Then a task for «Validação da chefia» reaches Segunda Chefia only

    @browser
    Scenario: The notice after submitting
      Given 146 requests for "Ajudas de custo" were started in 2026
      When Ana Ferreira starts a request for "Ajudas de custo" on 22/11/2026 and submits it
      Then she sees the notice «Pedido submetido» with "Referência AC-2026-0147"
