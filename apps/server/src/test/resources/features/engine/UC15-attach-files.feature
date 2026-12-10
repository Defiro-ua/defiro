# Draft for team review: the examples come from the acceptance criteria of issue #31, the web
# prototype (prototype/frontend: the «Certificado de presença», «Despesas» and «Outros documentos»
# screens of RequestFormPage, the messages of domain/trip.ts, and FileDrop in components/form) and
# the people, path and request of UC13's feature. No Example Mapping was run yet.
#
# Proposed for UC15 (2026-12-02), to confirm with the team:
#   - A file is attached as soon as it is chosen, in one of the form's files fields, and waits with
#     the request until it is submitted. One removed before then is deleted, bytes included. A
#     submitted request keeps its files; changing them is a correction (UC20).
#   - A file is a PDF, a JPG or a PNG of up to 10 MB, as the prototype has it, told by its content
#     whatever its name says.
#   - The certificate of attendance is a required files field of the form, «Certificado de
#     presença». Its dates are «Início do certificado» and «Fim do certificado» (Pedro, 2026-11-28).
#     Until a form can say that a date comes after another, the rule is found by their ids, as the
#     return after the departure is (UC13).
#
# Open questions:
#   - (Candeias) An expense is a row of four answers, one of them a file: the form fields of UC04
#     have no answer type for it, so criteria 1 to 4 and 8 wait for the form model.
#   - (Candeias) «Its own space» for the certificate is one screen with its dates and its file. Until
#     the Designer groups fields into screens, the form asks them one per screen.
#
# @wip on each scenario whose steps do not exist yet.
@UC15
Feature: Attach supporting files
  As a Requester,
  I want to attach the receipt of each expense and my certificate of attendance,
  so that the reviewers can check every amount and date.

  # People and path: as in UC13
  Background:
    Given these people work in the organization
      | name         | unit                        | job title                     | manager      | groups                                                       |
      | Rui Matos    | Divisão de Obras Municipais | Chefe de Divisão              | Helena Costa | Todos os trabalhadores, Chefias, Divisão de Obras Municipais |
      | Ana Ferreira | Divisão de Obras Municipais | Técnica Superior              | Rui Matos    | Todos os trabalhadores, Divisão de Obras Municipais          |
      | Carla Dias   | Divisão Financeira          | Técnica da Divisão Financeira | Rui Matos    | Todos os trabalhadores, Divisão Financeira                   |
    And the workflow "Ajudas de custo", with the code "AC", has the path
      | step                   | handled by                       |
      | Pedido                 | Todos os trabalhadores           |
      | Validação da chefia    | Chefias da unidade do requerente |
      | Verificação financeira | Divisão Financeira               |
      | Validação final        | RH · Formação                    |

  Rule: An expense can only be added together with its receipt. Type, date, amount and receipt are all mandatory

    @wip
    Scenario: An expense without its receipt is not added
      Given Ana Ferreira gave the departure "08/11/2026 07:30" and the return "10/11/2026 19:40"
      When she adds the expense "Transporte" of 23,40 € on 08/11/2026 without its receipt
      Then she is told next to "Comprovativo": "Junte o comprovativo desta despesa (fatura, bilhete ou mapa de quilómetros)."
      And the request has no expenses

    @wip
    Scenario: An expense with its receipt is added
      Given Ana Ferreira gave the departure "08/11/2026 07:30" and the return "10/11/2026 19:40"
      When she adds the expense "Transporte" of 23,40 € on 08/11/2026 with its receipt "bilhete_comboio.pdf"
      Then the request has the expense "Transporte" of 23,40 € on 08/11/2026, with its receipt "bilhete_comboio.pdf"

  Rule: An expense date must fall within the trip dates. The allowed range is shown under the field

    @wip
    Scenario: The expense date shows the dates it can have
      Given Ana Ferreira gave the departure "08/11/2026 07:30" and the return "10/11/2026 19:40"
      When she adds an expense
      Then she sees under its date "Entre 08/11/2026 e 10/11/2026 (datas da deslocação)."

    @wip
    Scenario: An expense outside the trip is not added
      Given Ana Ferreira gave the departure "08/11/2026 07:30" and the return "10/11/2026 19:40"
      When she adds the expense "Alojamento" of 61,00 € on 12/11/2026 with its receipt "fatura_hotel.pdf"
      Then she is told next to "Data": "Tem de estar entre 08/11/2026 e 10/11/2026."

  Rule: All errors of an expense appear together when adding it, each next to its field

    @wip
    Scenario: Every mistake of an expense is pointed out at once
      Given Ana Ferreira gave the departure "08/11/2026 07:30" and the return "10/11/2026 19:40"
      When she adds the expense "Transporte" with no date, no amount and no receipt
      Then she is told next to "Data": "Indique a data da despesa."
      And she is told next to "Valor": "Indique o valor da despesa."
      And she is told next to "Comprovativo": "Junte o comprovativo desta despesa (fatura, bilhete ou mapa de quilómetros)."

  Rule: If the trip dates change and an expense falls outside them, the row is marked «Fora das datas da deslocação» and the request cannot be submitted

    @wip
    Scenario: An expense left outside the trip stops the submission
      Given Ana Ferreira added the expense "Transporte" of 23,40 € on 10/11/2026 with its receipt "bilhete_comboio.pdf"
      When she changes the return to "09/11/2026 19:40"
      Then the expense "Transporte" is marked «Fora das datas da deslocação»
      And she cannot submit the request

  Rule: The certificate of attendance has its own space. Its start date, end date and file are mandatory, and the end cannot be before the start

    Scenario: The certificate goes with the request
      Given Ana Ferreira started a request for "Ajudas de custo"
      When she attaches "certificado_presenca.pdf" in «Certificado de presença»
      And she submits it
      Then the request has only the file "certificado_presenca.pdf"

    Scenario: A request without its certificate is not submitted
      Given Ana Ferreira started a request for "Ajudas de custo"
      When she submits it
      Then she is told next to "Certificado de presença": "Junte um ficheiro em «Certificado de presença»."
      And the request is not submitted

    Scenario Outline: The certificate's dates are both given, and it ends on or after the day it starts
      When Ana Ferreira gives "Início do certificado" "<start>" and "Fim do certificado" "<end>"
      Then she is told next to "<field>": "<message>"
      And the request is not submitted

      Examples:
        | start      | end        | field                 | message                                                    |
        |            | 09/11/2026 | Início do certificado | Indique a data de início do certificado.                   |
        | 08/11/2026 |            | Fim do certificado    | Indique a data de fim do certificado.                      |
        | 09/11/2026 | 08/11/2026 | Fim do certificado    | O fim do certificado tem de ser igual ou depois do início. |

    Scenario: A certificate of one day
      When Ana Ferreira gives "Início do certificado" "09/11/2026" and "Fim do certificado" "09/11/2026"
      Then the request is submitted with "Fim do certificado" "09/11/2026"

  Rule: Any other file goes in «Outros documentos», which is optional

    Scenario: A request without other documents is submitted
      When Ana Ferreira submits a request for "Ajudas de custo"
      Then the request has only the file "certificado_presenca.pdf"

    Scenario: Other documents go with the request
      Given Ana Ferreira started a request for "Ajudas de custo"
      When she attaches "certificado_presenca.pdf" in «Certificado de presença»
      And she attaches "convocatoria.pdf" in «Outros documentos»
      And she attaches "programa.pdf" in «Outros documentos»
      And she submits it
      Then the request has the files "certificado_presenca.pdf", "convocatoria.pdf" and "programa.pdf"

  # The web app's tests show the notices (apps/web/src/pages/RequestFormPage.test.tsx). The @browser
  # scenario waits for the screens of «Ajudas de custo», as UC13's do.
  Rule: Attached files can be removed, and each change shows a short notice, for example «Ficheiro junto»

    Scenario: A file removed before submitting does not go with the request
      Given Ana Ferreira started a request for "Ajudas de custo"
      And she attached "certificado_presenca.pdf" in «Certificado de presença»
      And she attached "convocatoria_errada.pdf" in «Outros documentos»
      When she removes the file "convocatoria_errada.pdf"
      And she submits it
      Then the request has only the file "certificado_presenca.pdf"

    Scenario: Only the requester attaches and removes the files of a request
      Given Ana Ferreira started a request for "Ajudas de custo"
      And she attached "certificado_presenca.pdf" in «Certificado de presença»
      When Carla Dias attaches "outro.pdf" in «Outros documentos» of Ana Ferreira's request
      And Carla Dias removes the file "certificado_presenca.pdf" of Ana Ferreira's request
      Then neither is done
      And Ana Ferreira's request still has "certificado_presenca.pdf"

    @browser @wip
    Scenario: Each change shows a short notice
      Given Ana Ferreira is at «Outros documentos» in a request for "Ajudas de custo"
      When she attaches "convocatoria.pdf"
      Then she sees «Ficheiro junto»
      When she removes the file "convocatoria.pdf"
      Then she sees «Ficheiro removido»

  Rule: Each expense row shows its receipt, and the reviewer can open it from that row

    @wip
    Scenario: The reviewer opens a receipt from its expense
      Given Ana Ferreira submitted a request with the expense "Transporte" of 23,40 € on 08/11/2026 and its receipt "bilhete_comboio.pdf"
      When Rui Matos reviews the request
      Then the expense "Transporte" shows its receipt "bilhete_comboio.pdf"
      And he can open it from that row

  # Proposed: the prototype's checks of a file
  Rule: A file is a PDF, a JPG or a PNG of up to 10 MB

    Scenario Outline: A PDF, a JPG or a PNG is attached
      Given Ana Ferreira started a request for "Ajudas de custo"
      When she attaches "<file>" in «Outros documentos»
      Then the file is attached

      Examples:
        | file                |
        | convocatoria.pdf    |
        | recibo_taxi.jpg     |
        | bilhete_metro.png   |

    Scenario: Another kind of file is refused, whatever its name says
      Given Ana Ferreira started a request for "Ajudas de custo"
      When she attaches the Word document "programa.pdf" in «Outros documentos»
      Then the file is not attached: "Não foi possível juntar «programa.pdf»: não é PDF, JPG nem PNG."

    Scenario: An empty file is refused
      Given Ana Ferreira started a request for "Ajudas de custo"
      When she attaches the empty file "convocatoria.pdf" in «Outros documentos»
      Then the file is not attached: "Não foi possível juntar «convocatoria.pdf»: está vazio."

    Scenario: A file of more than 10 MB is refused
      Given Ana Ferreira started a request for "Ajudas de custo"
      When she attaches "digitalizacao.pdf", of 11 MB, in «Outros documentos»
      Then the file is not attached: "Não foi possível juntar o ficheiro: tem mais de 10 MB."
