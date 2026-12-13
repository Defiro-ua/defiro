# Draft for team review: the examples come from the acceptance criteria of UC06. The days that count
# are the ones of the CPA (art. 87.º): the calculation has its own unit tests (WorkingDaysTest).
@UC06
Feature: Set legal deadlines for each step
  As a Workflow Manager,
  I want to set the legal deadline of each step,
  so that participants know how long they have to act.

  Background:
    Given Sofia Almeida is a Workflow Manager
    And the organization has the groups "Chefias", "Divisão de Obras Municipais", "Divisão Financeira", "Recursos Humanos" and "RH · Formação"
    And she is designing the workflow "Ajudas de custo"

  Rule: Each step has a mandatory deadline in working days, from 1 to 90
    # The request is made by the requester and has no deadline.
    # open question: what happens to a request step that comes with a deadline, for example in a file?

    Scenario: A step with no deadline cannot be created
      Given the step "Validação da chefia" has no deadline
      When she creates the workflow
      Then it is refused with "Passo 2 («Validação da chefia»): indique o prazo legal, de 1 a 90 dias úteis."

    Scenario Outline: A deadline of <deadline> working days is out of range
      Given the step "Validação da chefia" has a deadline of <deadline> working days
      When she creates the workflow
      Then it is refused with "Passo 2 («Validação da chefia»): o prazo legal tem de ser de 1 a 90 dias úteis."

      Examples:
        | deadline |
        | 0        |
        | 91       |

    Scenario Outline: A deadline of <deadline> working days is accepted
      Given the step "Validação da chefia" has a deadline of <deadline> working days
      When she creates the workflow
      Then "Ajudas de custo" is active as version 1

      Examples:
        | deadline |
        | 1        |
        | 90       |

    Scenario: The request needs no deadline
      Given the workflow is complete
      When she creates the workflow
      Then "Ajudas de custo" is active as version 1
      And the step "Pedido" has no deadline

  @browser
  Rule: The help text «De 1 a 90 dias úteis» is shown before anything is typed

    Scenario: The help of an empty deadline
      Given the step "Validação da chefia" has no deadline
      When she opens the deadline of "Validação da chefia"
      Then the deadline is empty, with the help "De 1 a 90 dias úteis"

  @browser
  Rule: A value outside the range shows an error straight away
    # While typing, before «Continuar» and without leaving the field.

    Scenario: A deadline of 200 working days
      Given she is setting the deadline of "Validação da chefia"
      When she types a deadline of 200 working days
      Then she is told straight away "Passo 2 («Validação da chefia»): o prazo legal tem de ser de 1 a 90 dias úteis."

  @browser
  Rule: The workflow summary shows the total deadline in working days
    # open question: how is a total of one day written, «1 dia útil»?

    Scenario: The total of two review steps
      Given the step "Validação da chefia" has a deadline of 5 working days
      And the step "Verificação financeira" has a deadline of 10 working days
      When she opens the summary of the workflow
      Then the summary shows a total deadline of 15 working days

  # The inbox is UC27's (Engine). The request is submitted by Ana Ferreira through UC13, and the task
  # is in the inbox of Rui Matos, the «Chefias» of her unit (InboxSteps).
  Rule: In the inbox, each task shows its due date, calculated from the step's deadline

    # Good Friday, 03/04/2026, and the weekend do not count.
    Scenario: The due date of a task
      Given "Ajudas de custo" was created with a deadline of 5 working days for "Validação da chefia"
      When a request reaches "Validação da chefia" on "01/04/2026"
      Then the task appears in the inbox with the due date "09/04/2026"
