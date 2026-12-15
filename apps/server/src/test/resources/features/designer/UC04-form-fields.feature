# Draft for team review: the examples come from the acceptance criteria of issues #28, #92 and #95 and the
# request form of the web prototype (prototype/frontend, apps/web/src/domain/designer.ts). The fields
# of the request are the questions of the request form. A review step can have fields too (#92), for
# what its reviewer records, such as the amount to reimburse of «Ajudas de custo» (UC15, #31). The
# questions are grouped in screens, a period links a start and an end date, and the workflow has a
# code for its references (#95, from UC13's questions on #30).
@UC04
Feature: Define the form fields of each step
  As a Workflow Manager,
  I want to choose the questions the request form asks,
  so that the platform generates the form without programming.

  Background:
    Given Sofia Almeida is a Workflow Manager
    And the organization has the groups "Chefias", "Divisão de Obras Municipais", "Divisão Financeira", "Recursos Humanos" and "RH · Formação"
    And she is designing the workflow "Ajudas de custo"

  @browser
  Rule: Name, organizational unit and manager are filled in from the profile and are never asked

    Scenario: The request form starts with the profile
      When she opens the request form of the workflow
      Then the form shows "Nome", "Unidade orgânica" and "Chefia direta" from the profile, and she cannot change them

  Rule: Each field is created on its own screen with a label, an answer type and whether it is mandatory

    Scenario: A question joins the request form
      When she adds the question "Material pedido", a short text that is mandatory
      Then the request form asks "Material pedido", a short text that is mandatory

    @browser
    Scenario: A question has its own screen
      When she adds a question to the request form
      Then she sees the screen of the question, with its label, its answer type and whether it is mandatory

  @browser
  Rule: The answer type is chosen from cards with examples

    Scenario: The answer types
      When she adds a question to the request form
      Then she can choose "Texto curto", "Texto longo", "Número", "Data", "Data e hora", "Sim ou não", "Escolha única", "Ficheiros", "NIF" and "IBAN"

  Rule: A single-choice field needs at least two options

    Scenario: A single choice with one option cannot be created
      Given the request form asks "Transporte", a single choice of "Carro próprio" only
      When she creates the workflow
      Then it is refused with "Formulário do pedido, campo 1 («Transporte»): faltam opções de resposta (pelo menos duas)."

  @browser
  Rule: A field with no label, or a choice with no options, is flagged in the field list

    Scenario: A question with no label
      Given the request form has a question with no label
      When she opens the request form of the workflow
      Then the question is flagged with «Falta o rótulo»

  @browser
  Rule: Fields can be moved up or down and removed

    Scenario: Moving a question up
      Given the request form asks "Local da deslocação" and then "Transporte"
      When she moves the question "Transporte" up
      Then the request form asks "Transporte" and then "Local da deslocação"

    Scenario: Removing a question
      Given the request form asks "Local da deslocação" and then "Transporte"
      When she removes the question "Transporte"
      Then the request form asks "Local da deslocação" only

  Rule: The workflow cannot be created without at least one question for the requester

    Scenario: A workflow with no question
      Given the workflow is complete but its request form has no question
      When she creates the workflow
      Then it is refused with "Formulário do pedido: ainda não tem perguntas para quem faz o pedido… crie pelo menos uma pergunta, por exemplo «Material pedido»"

  # The generated form is «Novo pedido», which UC13 builds (Engine): this rule runs once it exists.
  @wip
  Rule: In the generated form, optional fields say «(opcional)», number fields only take digits and dates are written as dd/mm/aaaa

    Scenario: How the generated form shows each field
      Given the request form asks "Justificação", an optional long text, "Quilómetros", a number, and "Data de partida", a date
      When a requester opens the form of "Ajudas de custo"
      Then "Justificação" says «(opcional)»
      And "Quilómetros" only takes digits
      And "Data de partida" is written as dd/mm/aaaa

  # Fields on review steps (#92)
  Rule: Any step can have fields, with the same answer types and screens as the request form

    Scenario: A review step asks its reviewer for the amount to reimburse
      Given the workflow is complete
      When she gives "Verificação financeira" the field "Valor a reembolsar", a number that is mandatory
      Then "Verificação financeira" asks its reviewer "Valor a reembolsar", a number that is mandatory

    @browser
    Scenario: A review step's fields have their own screen, after its reasons
      Given the path is "Pedido", "Verificação financeira"
      When she goes on from the reasons of "Verificação financeira"
      Then she sees the screen «O que pede «Verificação financeira» a quem revê?»
      And she can add a field there, with the same answer types as the request form

  Rule: A review step's fields follow the same rules as the request's

    Scenario: A review step's field with no label
      Given the workflow is complete
      And "Verificação financeira" asks its reviewer a question with no label
      When she creates the workflow
      Then it is refused with "Passo 3 («Verificação financeira»), campo 1: falta o rótulo."

  Rule: Each question has an id of its own in the whole workflow
    # With the same id in two steps, the designer could not tell the questions apart (#93)

    Scenario: A file that gives two questions the same id is not loaded
      Given she has the file of the workflow "Horas extraordinárias" with the path "Pedido", "Validação da chefia"
      And the file's "Pedido" and "Validação da chefia" both ask a question with the id "valor"
      When she loads the file
      Then the file is refused with "O ficheiro tem mais do que uma pergunta com o id «valor». Cada pergunta precisa de um id só seu."

    Scenario: A workflow that gives two questions the same id cannot be created
      Given the workflow is complete
      And the request form asks "Valor pedido" with the id "valor"
      And "Verificação financeira" asks its reviewer "Valor a reembolsar" with the id "valor"
      When she creates the workflow
      Then it is refused with "Passo 3 («Verificação financeira»), campo 1 («Valor a reembolsar»): o id «valor» já é de outra pergunta."

  Rule: Only the request needs at least one question

    Scenario: A review step with no fields
      Given the workflow is complete
      And "Validação da chefia" asks its reviewer nothing
      When she creates the workflow
      Then "Ajudas de custo" is active as version 1

  Rule: A review step's fields go into the published specification

    Scenario: The workflow's file has a review step's fields
      Given the workflow is complete
      And "Verificação financeira" asks its reviewer "Valor a reembolsar", a number that is mandatory
      When she creates the workflow
      Then "Ajudas de custo" is active as version 1
      And the workflow's file gives "Verificação financeira" the field "Valor a reembolsar", a number that is mandatory

  @browser
  Rule: The review shown before creating the workflow lists the fields of each step

    Scenario: The review shows a review step's fields
      Given "Verificação financeira" asks its reviewer "Valor a reembolsar", a number that is mandatory
      When she opens the review of the workflow
      Then she sees "Valor a reembolsar" in the path, under "Verificação financeira"

  # Screens, periods and the workflow's code (#95)
  @browser
  Rule: The questions are grouped in screens, each under its title, and the profile is on the first one

    Scenario: The field list shows each screen with its questions
      Given the request form asks "NIF" and "IBAN" on the screen "Dados", then "Partida" on the screen "Datas"
      When she opens the request form of the workflow
      Then she sees the screen "Dados" with "NIF" and "IBAN", then the screen "Datas" with "Partida"
      And the profile comes first, on the screen "Dados"

    Scenario: A question chooses its screen
      Given the request form asks "NIF" and "IBAN" on the screen "Dados", then "Partida" on the screen "Datas"
      When she adds the question "Morada" on the screen "Dados"
      Then she sees the screen "Dados" with "NIF", "IBAN" and "Morada", then the screen "Datas" with "Partida"

    Scenario: Moving a screen up moves its questions
      Given the request form asks "NIF" and "IBAN" on the screen "Dados", then "Partida" on the screen "Datas"
      When she moves the screen "Datas" up
      Then she sees the screen "Datas" with "Partida", then the screen "Dados" with "NIF" and "IBAN"

  Rule: A draft keeps the questions of each screen together, in the order their screens first appear
    # A file, or a draft saved through the API, can have a screen's questions apart

    Scenario: The questions of a screen that come apart are put together
      When she saves the request form with "NIF" on the screen "Dados", "Partida" on the screen "Datas" and "IBAN" on the screen "Dados"
      Then the request form asks "NIF", "IBAN" and "Partida", in this order

  Rule: A period is two dates of the same type on the same screen, and its end cannot be before its start

    @browser
    Scenario: Adding a period
      When she adds a period to the request form
      Then the request form asks "Início" and then "Fim", two dates on the same screen
      And "Fim" cannot be before "Início"

    Scenario: The workflow's file has the period
      Given the workflow is complete
      And the request form asks "Partida" and "Regresso", a period of dates and times on the screen "Datas"
      When she creates the workflow
      Then "Ajudas de custo" is active as version 1
      And the workflow's file says "Regresso" cannot be before "Partida", both on the screen "Datas"

  Rule: A period that does not start on an earlier date of the same type, on the same screen, is flagged

    Scenario: A period whose dates are on different screens
      Given the workflow is complete
      And the request form asks "Partida" on the screen "Ida", and "Regresso" on the screen "Volta", which cannot be before "Partida"
      When she creates the workflow
      Then it is refused with "Formulário do pedido, campo 3 («Regresso»): o período tem de começar numa data do mesmo tipo, antes deste campo e no mesmo ecrã."

  Rule: The workflow has a code for its references, from the initials of its name unless she changes it

    @browser
    Scenario: The code comes from the name
      When she opens the name of the workflow
      Then its code is "AC"

    @browser
    Scenario: A code another workflow has is pointed out, and allowed
      # Their requests share the numbering, so no two references are the same
      Given the workflow "Apoio ao cidadão" was created
      When she opens the name of the workflow
      Then its code is "AC"
      And she is told that "Apoio ao cidadão" already has the code "AC"

    Scenario: A code that is not 2 to 4 capital letters
      Given the workflow is complete
      And she gives the workflow the code "A1"
      When she creates the workflow
      Then it is refused with "O código do workflow tem de ter de 2 a 4 letras maiúsculas, por exemplo AC."

    Scenario: The workflow's file has the code
      Given the workflow is complete
      And she gives the workflow the code "AJC"
      When she creates the workflow
      Then the workflow's file has the code "AJC"
