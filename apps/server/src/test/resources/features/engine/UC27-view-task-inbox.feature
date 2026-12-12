# Draft for team review: the examples come from the acceptance criteria of UC27 (and of UC06 #5 and
# UC20 #1, which point at the inbox), with the people and request AC-2026-0147 of UC17. No Example
# Mapping was run yet.
#
# The inbox is GET /api/engine/inbox: a list, one item per task waiting for the person. UC17 built a
# minimal one; UC27 adds to it and renames nothing (UC17, UC18 and UC19 still read it). Each item:
#   task               the id of the task, or null for a request to correct (a return opens no task:
#                      the returned request is found by its state, see docs/uc13-engine-handoff.md)
#   reference          «AC-2026-0147»
#   requester          the requester's name, as at the submission, «Ana Ferreira»
#   requesterJobTitle  NEW: the requester's job title, as at the submission, «Técnica Superior»
#   workflow           NEW: the workflow's name, «Ajudas de custo»
#   step               the name of the step the task is for, or the step that last returned a request
#   dueOn              NEW: the due date, ISO 8601 («2026-04-09»), or null when the step has no deadline
#   deadlineState      UPCOMING, SOON (one or two working days), TODAY, OVERDUE or null
#   overdue            NEW: true when dueOn is before today (the app's clock, in Lisbon); false otherwise
#   kind               NEW: "review" (a task to decide) or "correct" (a returned request, to correct)
#   reasons            NEW: the reasons of the return, for "correct"; empty for "review"
#   reviewer, mine     as UC17 has them: who took the task, and whether it is the person themselves
#
# The due date (UC06 #5): the step's legal deadline, counted in working days (CPA art. 87.º, as
# WorkingDaysTest shows) from the day the request reaches the step, which does not count. The day is
# the app's clock's (SettableClock), so the scenarios fix it.
#   01/04/2026 + 5 working days = 09/04/2026 (Good Friday, 03/04, and the weekend do not count)
#   06/04/2026 + 2 working days = 08/04/2026
#   06/04/2026 + 3 working days = 09/04/2026
#   07/04/2026 + 5 working days = 14/04/2026
#   06/04/2026 + 5 working days = 13/04/2026
#   07/04/2026 + 2 working days = 09/04/2026
#   08/04/2026 + 2 working days = 10/04/2026
#
# Decisions for the team to confirm:
#   - Order: the most urgent first, by due date; on the same due date, the oldest first; tasks with
#     no due date after all the others, the oldest first. «so that I know what to do next and by
#     when» (the user story) reads as «what is due first, first».
#   - A task is overdue from the day after its due date: on the due date itself it is still on time.
#   - A request to correct has no task, no due date and is never overdue: a return opens no task, and
#     the request step has no deadline (UC06: «The request is made by the requester and has no
#     deadline»).
#   - A resubmitted request reaches its first review step again, so its due date counts again from the
#     day of the resubmission. Undoing a return gives the task back with the due date it had.
#   - Returns come between dated and undated reviews, oldest last-return date first.
#
# Stand-ins, as in UC17: UC13 (the request is submitted by a test step, ProcedureSeed), UC20 («Ana
#   resubmitted it» is ProcedureSeed's resubmission), UC01 (the directory of accounts).
# PLACEHOLDER, to revisit: Paulo Reis is not in the mockup: a second requester of Rui's unit, so the
#   inbox shows two different requesters. «Horas extraordinárias» is a placeholder workflow, so two
#   tasks have different deadlines.
@UC27
Feature: View my task inbox
  As a Workflow Participant,
  I want one list of the tasks waiting for me,
  so that I know what to do next and by when.

  Background:
    Given these people work in the organization
      | name          | unit                        | job title                     | manager      | groups                                                       |
      | Rui Matos     | Divisão de Obras Municipais | Chefe de Divisão              | Helena Costa | Todos os trabalhadores, Chefias, Divisão de Obras Municipais |
      | Ana Ferreira  | Divisão de Obras Municipais | Técnica Superior              | Rui Matos    | Todos os trabalhadores, Divisão de Obras Municipais          |
      | Paulo Reis    | Divisão de Obras Municipais | Assistente Técnico            | Rui Matos    | Todos os trabalhadores, Divisão de Obras Municipais          |
      | Carla Dias    | Divisão Financeira          | Técnica da Divisão Financeira | Rui Matos    | Todos os trabalhadores, Divisão Financeira                   |
      | Joana Pires   | Recursos Humanos            | Técnica de Recursos Humanos   | Rui Matos    | Todos os trabalhadores, Recursos Humanos, RH · Formação      |
      | Sofia Almeida | Modernização Administrativa | Gestora de workflows          | Rui Matos    | Todos os trabalhadores                                       |
    And the workflow "Ajudas de custo" has the path, with deadlines in working days
      | step                   | handled by                       | deadline | reasons to return                                       |
      | Pedido                 | Todos os trabalhadores           |          |                                                         |
      | Validação da chefia    | Chefias da unidade do requerente | 5        | Preenchido incorretamente; Falta documento comprovativo |
      | Verificação financeira | Divisão Financeira               | 3        |                                                         |
      | Validação final        | RH · Formação                    | 2        |                                                         |
    And the workflow "Horas extraordinárias" has the path, with deadlines in working days
      | step                | handled by                       | deadline | reasons to return |
      | Pedido              | Todos os trabalhadores           |          |                   |
      | Validação da chefia | Chefias da unidade do requerente | 2        |                   |
      | Validação final     | RH · Formação                    | 2        |                   |

  Rule: The inbox is the first screen after signing in
    # UC01 #3 checks the same; it is here so UC27 reads whole.

    Scenario: Signing in lands on the inbox
      When Ana Ferreira signs in
      Then she lands on her task inbox

  Rule: Each task shows the request reference, the requester's name and job title, the workflow, the step and the due date
    # The inbox is read days after the request reached the step, so a due date counted from the day
    # the inbox is read, instead of the day the request arrived, shows a different date.

    Scenario: A task shows what it is about and by when
      Given Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" on 01/04/2026
      And today is 02/04/2026
      When Rui Matos looks at the inbox
      Then he sees these tasks, in this order
        | reference    | requester    | job title        | workflow        | step                | due on     | task      |
        | AC-2026-0147 | Ana Ferreira | Técnica Superior | Ajudas de custo | Validação da chefia | 09/04/2026 | to review |

    Scenario: The due date counts from the day the request reaches the step, with that step's deadline
      Given Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" on 01/04/2026
      And Rui Matos approved the request "AC-2026-0147" on 06/04/2026
      And today is 08/04/2026
      When Carla Dias looks at the inbox
      Then she sees these tasks, in this order
        | reference    | requester    | job title        | workflow        | step                   | due on     |
        | AC-2026-0147 | Ana Ferreira | Técnica Superior | Ajudas de custo | Verificação financeira | 09/04/2026 |

  Rule: The most urgent task comes first
    # Decision for the team to confirm: by due date, the earliest first; on the same due date, the
    # oldest first; tasks with no due date after all the others, the oldest first (see the top of
    # the file).

    Scenario: A newer task due sooner comes first
      Given Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" on 01/04/2026
      And Paulo Reis submitted the request "HE-2026-0003" for "Horas extraordinárias" on 06/04/2026
      And today is 07/04/2026
      When Rui Matos looks at the inbox
      Then he sees these tasks, in this order
        | reference    | requester    | job title          | workflow              | step                | due on     |
        | HE-2026-0003 | Paulo Reis   | Assistente Técnico | Horas extraordinárias | Validação da chefia | 08/04/2026 |
        | AC-2026-0147 | Ana Ferreira | Técnica Superior   | Ajudas de custo       | Validação da chefia | 09/04/2026 |

    Scenario: A newer task due later comes last
      Given Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" on 01/04/2026
      And Paulo Reis submitted the request "HE-2026-0003" for "Horas extraordinárias" on 08/04/2026
      When Rui Matos looks at the inbox
      Then he sees these tasks, in this order
        | reference    | requester    | job title          | workflow              | step                | due on     |
        | AC-2026-0147 | Ana Ferreira | Técnica Superior   | Ajudas de custo       | Validação da chefia | 09/04/2026 |
        | HE-2026-0003 | Paulo Reis   | Assistente Técnico | Horas extraordinárias | Validação da chefia | 10/04/2026 |

    Scenario: On the same due date, the oldest task comes first
      # 01/04/2026 + 5 working days and 07/04/2026 + 2 working days are both 09/04/2026.
      Given Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" on 01/04/2026
      And Paulo Reis submitted the request "HE-2026-0003" for "Horas extraordinárias" on 07/04/2026
      And today is 08/04/2026
      When Rui Matos looks at the inbox
      Then he sees these tasks, in this order
        | reference    | requester    | job title          | workflow              | step                | due on     |
        | AC-2026-0147 | Ana Ferreira | Técnica Superior   | Ajudas de custo       | Validação da chefia | 09/04/2026 |
        | HE-2026-0003 | Paulo Reis   | Assistente Técnico | Horas extraordinárias | Validação da chefia | 09/04/2026 |

    Scenario: Dated tasks come before corrections, followed by undated tasks in creation order
      # PLACEHOLDER: «Material de escritório» is a workflow whose review step has no deadline, as a
      # workflow deployed straight to the Engine can have (UC06 only makes the Designer ask for one).
      Given the workflow "Material de escritório" has the path, with deadlines in working days
        | step                | handled by                       | deadline | reasons to return |
        | Pedido              | Todos os trabalhadores           |          |                   |
        | Validação da chefia | Chefias da unidade do requerente |          |                   |
        | Validação final     | RH · Formação                    | 2        |                   |
      And the workflow "Compras" has the path, with deadlines in working days
        | step                 | handled by             | deadline | reasons to return |
        | Pedido               | Todos os trabalhadores |          |                   |
        | Análise de orçamento | Divisão Financeira     | 3        | Falta orçamento   |
        | Validação final      | RH · Formação          | 2        |                   |
      And Rui Matos submitted the request "CO-2026-0001" for "Compras" on 01/04/2026
      And Carla Dias returned the request "CO-2026-0001" on 02/04/2026 for "Falta orçamento" with the message "Junte o orçamento."
      And Paulo Reis submitted the request "ME-2026-0001" for "Material de escritório" on 01/04/2026
      And Ana Ferreira submitted the request "ME-2026-0002" for "Material de escritório" on 02/04/2026
      And Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" on 06/04/2026
      And today is 07/04/2026
      When Rui Matos looks at the inbox
      Then he sees these tasks, in this order
        | reference    | requester    | job title          | workflow               | step                | due on     |
        | AC-2026-0147 | Ana Ferreira | Técnica Superior   | Ajudas de custo        | Validação da chefia | 13/04/2026 |
        | CO-2026-0001 | Rui Matos    | Chefe de Divisão   | Compras                | Análise de orçamento |            |
        | ME-2026-0001 | Paulo Reis   | Assistente Técnico | Material de escritório | Validação da chefia |            |
        | ME-2026-0002 | Ana Ferreira | Técnica Superior   | Material de escritório | Validação da chefia |            |

  Rule: The inbox lists only the tasks waiting for the person
    # Who the candidates of a step are is UC17's (and UC05's); this checks the inbox follows them.

    Scenario: A task leaves the inbox once decided, and reaches the next step's people
      Given Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" on 01/04/2026
      And Rui Matos approved the request "AC-2026-0147" on 06/04/2026
      When Rui Matos looks at the inbox
      Then he has no tasks
      And Carla Dias has 1 task

    Scenario: The task is not in the inbox of someone outside the step's group, nor of the requester
      Given Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" on 01/04/2026
      When Carla Dias looks at the inbox
      Then she has no tasks
      And Ana Ferreira has no tasks

  Rule: Deadlines show whether they are overdue
    # The state's text and icon are the web's (InboxPage.test.tsx); the Engine says whether it is overdue.

    Scenario Outline: A task due on 09/04/2026, seen on <today>, is <state>
      Given Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" on 01/04/2026
      And today is <today>
      When Rui Matos looks at the inbox
      Then the task of "AC-2026-0147" is <state>

      Examples:
        | today      | state    |
        | 06/04/2026 | UPCOMING |
        | 07/04/2026 | SOON     |
        | 08/04/2026 | SOON     |
        | 09/04/2026 | TODAY    |
        | 10/04/2026 | OVERDUE  |

    Scenario: Good Friday and the weekend do not count towards the two working days of advance warning
      Given Ana Ferreira submitted the request "HE-2026-0003" for "Horas extraordinárias" on 02/04/2026
      When Rui Matos looks at the inbox
      Then the task of "HE-2026-0003" is SOON

  Rule: Returned requests appear in the requester's inbox as a task to correct
    # UC20 #1: «marked as returned and showing the reasons». Correcting it is UC20 (Dinis).

    Background:
      Given Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" on 01/04/2026
      And Rui Matos returned the request "AC-2026-0147" on 06/04/2026 for "Preenchido incorretamente; Falta documento comprovativo" with the message "Corrija a data de regresso e junte o certificado, por favor."

    Scenario: The requester has the returned request to correct, with the reasons
      When Ana Ferreira looks at the inbox
      Then she sees these tasks, in this order
        | reference    | requester    | job title        | workflow        | step                | task       | reasons                                                 |
        | AC-2026-0147 | Ana Ferreira | Técnica Superior | Ajudas de custo | Validação da chefia | to correct | Preenchido incorretamente; Falta documento comprovativo |
      And the request "AC-2026-0147" to correct has no task and no due date, and is not overdue

    Scenario: Corrections follow the date of the latest return, not the original submission
      Given Ana Ferreira submitted the request "AC-2026-0148" for "Ajudas de custo" on 07/04/2026
      And Rui Matos returned the request "AC-2026-0148" on 08/04/2026 for "Preenchido incorretamente" with the message "Corrija a data."
      And Ana Ferreira resubmitted the request "AC-2026-0147" on 09/04/2026
      And Rui Matos returned the request "AC-2026-0147" on 10/04/2026 for "Falta documento comprovativo" with the message "Falta o certificado."
      When Ana Ferreira looks at the inbox
      Then she sees these tasks, in this order
        | reference    | task       | reasons                      |
        | AC-2026-0148 | to correct | Preenchido incorretamente    |
        | AC-2026-0147 | to correct | Falta documento comprovativo |

    Scenario: Nobody else has it to correct
      When Rui Matos looks at the inbox
      Then he has no tasks
      And Paulo Reis has no tasks
      And Carla Dias has no tasks

    Scenario: Once resubmitted, it leaves the requester's inbox and is due again from that day
      Given Ana Ferreira resubmitted the request "AC-2026-0147" on 07/04/2026
      And today is 09/04/2026
      When Rui Matos looks at the inbox
      Then he sees these tasks, in this order
        | reference    | requester    | job title        | workflow        | step                | due on     | task      |
        | AC-2026-0147 | Ana Ferreira | Técnica Superior | Ajudas de custo | Validação da chefia | 14/04/2026 | to review |
      And Ana Ferreira has no tasks

    Scenario: Returned again, it shows the reasons of the newest return
      Given Ana Ferreira resubmitted the request "AC-2026-0147" on 07/04/2026
      And Rui Matos returned the request "AC-2026-0147" on 08/04/2026 for "Falta documento comprovativo" with the message "Falta o certificado de presença."
      When Ana Ferreira looks at the inbox
      Then she sees these tasks, in this order
        | reference    | requester    | job title        | workflow        | step                | task       | reasons                      |
        | AC-2026-0147 | Ana Ferreira | Técnica Superior | Ajudas de custo | Validação da chefia | to correct | Falta documento comprovativo |

    Scenario: Undoing the return takes it from the requester, and the reviewer has it back with its first due date
      # As UC18: the task goes back to who decided, taken by him. Its due date is the one it had.
      Given Rui Matos undid the return of the request "AC-2026-0147" on 07/04/2026
      And today is 08/04/2026
      When Rui Matos looks at the inbox
      Then he sees these tasks, in this order
        | reference    | requester    | job title        | workflow        | step                | due on     | task      |
        | AC-2026-0147 | Ana Ferreira | Técnica Superior | Ajudas de custo | Validação da chefia | 09/04/2026 | to review |
      And Ana Ferreira has no tasks

  Rule: When there are no tasks, the inbox says so
    # The Engine gives an empty list; the web says «Não tem tarefas à sua espera» (InboxPage.test.tsx).

    Scenario: Someone with nothing waiting
      When Sofia Almeida looks at the inbox
      Then she has no tasks

  # Criteria 3, 6 and 7 are the web's, in a real browser here and in apps/web/src/pages/InboxPage.test.tsx.

  @browser
  Rule: A task opens in one click

    Scenario: «Rever» opens the request to review
      Given Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" on 01/04/2026
      When Rui Matos chooses «Rever» on "AC-2026-0147" in the inbox
      Then in one click he is reviewing the request "AC-2026-0147"

    Scenario: «Corrigir» opens the returned request to correct (UC20)
      Given Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" on 01/04/2026
      And Rui Matos returned the request "AC-2026-0147" on 06/04/2026 for "Preenchido incorretamente" with the message "Corrija a data de regresso, por favor."
      When Ana Ferreira chooses «Corrigir» on "AC-2026-0147" in the inbox
      Then in one click she is correcting the request "AC-2026-0147"

  @browser
  Rule: After a decision, the user returns to the inbox, where the notice of what they did appears

    Scenario: Back in the inbox after approving
      Given Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" on 01/04/2026
      When Rui Matos approves "AC-2026-0147" in the browser
      Then he is in the inbox again, with the notice «Pedido aprovado»
      And "AC-2026-0147" is no longer in the inbox

  @browser
  Rule: Deadlines and states are shown with text and an icon, not with colour alone

    Scenario: On time and overdue, each in words and with an icon of its own
      Given Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" on 01/04/2026
      And Paulo Reis submitted the request "HE-2026-0003" for "Horas extraordinárias" on 08/04/2026
      And today is 10/04/2026
      When Rui Matos signs in with the browser
      Then "AC-2026-0147" shows «Prazo ultrapassado: 09/04/2026» with an icon
      And "HE-2026-0003" shows «Vence hoje: 10/04/2026» with an icon
      And the icon of «Prazo ultrapassado: 09/04/2026» on "AC-2026-0147" differs from the icon of «Vence hoje: 10/04/2026» on "HE-2026-0003"

    Scenario: A returned request, in words and with an icon
      Given Ana Ferreira submitted the request "AC-2026-0147" for "Ajudas de custo" on 01/04/2026
      And Rui Matos returned the request "AC-2026-0147" on 06/04/2026 for "Preenchido incorretamente" with the message "Corrija a data de regresso, por favor."
      When Ana Ferreira signs in with the browser
      Then "AC-2026-0147" shows «Devolvido para correção» with an icon
