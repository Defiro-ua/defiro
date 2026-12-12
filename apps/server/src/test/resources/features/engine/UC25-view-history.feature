# language: pt
#
# Rascunho para revisão da equipa e da CMA. Os exemplos vêm dos critérios do issue #38, reescritos
# depois da sessão de perguntas de 12/12/2026 (Bernardo) e da decisão da equipa sobre o que o
# requerente vê. As pessoas, o percurso e o pedido AC-2026-0147 são os do UC17 e do UC18 (personas
# do protótipo).
#
# O que este ficheiro não repete, porque já está provado noutro lado:
#   - os textos «submeteu o pedido» (UC13), «aprovou o passo», «aceitou» e «libertou a tarefa»,
#     «desfez», «não conseguiu passar o pedido» (UC17), «devolveu para correção» e «rejeitou o
#     pedido», com os motivos e a mensagem (UC18), e as notas contadas (UC19);
#   - quem não participa num pedido não o encontra, nem aos seus ficheiros (UC17);
#   - numa devolução ou rejeição, o requerente vê os motivos, a mensagem e as notas, com o nome e o
#     cargo de quem decidiu (UC18, UC19).
#
# Substitutos, até os donos os construírem (cada um marcado no código para o seu dono):
#   - UC22 (Bernardo): «Joana Pires validou e fechou o pedido» é um passo de teste que escreve o fecho.
#   - UC20 (Dinis): a correção e o reenvio da Ana Ferreira são passos de teste, como no UC17.
#   - UC13, UC15, UC27 e UC01: como no UC17.
@UC25 @wip
Funcionalidade: Ver o histórico do pedido
  Como revisor de um pedido,
  quero ver tudo o que lhe aconteceu,
  para saber quem fez o quê e quando.

  Como requerente,
  quero saber em que estado está o meu pedido,
  sem os passos internos da revisão.

  Contexto:
    Dado que estas pessoas trabalham na organização
      | nome           | unidade                     | cargo                         | chefia       | grupos                                                       |
      | Rui Matos      | Divisão de Obras Municipais | Chefe de Divisão              | Helena Costa | Todos os trabalhadores, Chefias, Divisão de Obras Municipais |
      | Ana Ferreira   | Divisão de Obras Municipais | Técnica Superior              | Rui Matos    | Todos os trabalhadores, Divisão de Obras Municipais          |
      | Carla Dias     | Divisão Financeira          | Técnica da Divisão Financeira | Rui Matos    | Todos os trabalhadores, Divisão Financeira                   |
      | Joana Pires    | Recursos Humanos            | Técnica de Recursos Humanos   | Rui Matos    | Todos os trabalhadores, Recursos Humanos, RH · Formação      |
    E o workflow "Ajudas de custo" tem o percurso
      | passo                  | tratado por                      | motivos de devolução                                    | motivos de rejeição                            |
      | Pedido                 | Todos os trabalhadores           |                                                         |                                                |
      | Validação da chefia    | Chefias da unidade do requerente | Preenchido incorretamente; Falta documento comprovativo | Deslocação não autorizada; Fora do prazo legal |
      | Verificação financeira | Divisão Financeira               |                                                         |                                                |
      | Validação final        | RH · Formação                    |                                                         |                                                |
    E Ana Ferreira submeteu o pedido "AC-2026-0147" de "Ajudas de custo" com
      | campo                 | resposta                        |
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
    E com os ficheiros "bilhete_comboio.pdf" e "fatura_hotel.pdf"

  @browser
  Regra: Para quem revê, a página do pedido tem a secção «Histórico do pedido · N registos», fechada
    # Um registo é uma coisa que aconteceu. Uma decisão que leva o pedido a outro passo lê-se em duas
    # linhas («… aprovou o passo …» e «Passou ao passo …»), mas é um só registo.
    # Com um só registo, lê-se «1 registo».

    Cenário: A secção começa fechada e conta os registos
      Quando Rui Matos revê o pedido "AC-2026-0147"
      Então Rui Matos vê a secção «Histórico do pedido · 2 registos», sem a lista
      # 2 registos: a submissão da Ana Ferreira e a tarefa que o Rui Matos aceitou ao escolher «Rever».

  @browser
  Regra: «Ver histórico» abre a lista e passa a «Esconder histórico»

    Cenário: Abrir o histórico
      Dado que Rui Matos está a rever o pedido "AC-2026-0147"
      Quando Rui Matos escolhe «Ver histórico»
      Então Rui Matos vê a lista do histórico, e o botão passa a «Esconder histórico»

    Cenário: Fechar o histórico
      Dado que Rui Matos está a rever o pedido "AC-2026-0147", com o histórico aberto
      Quando Rui Matos escolhe «Esconder histórico»
      Então a lista do histórico desaparece, e o botão volta a «Ver histórico»

  Regra: Cada registo mostra a data e a hora, o nome e o cargo de quem agiu, e a ação
    # O nome e o cargo são os que a pessoa tinha nesse momento.
    # Uma correção diz o que mudou, pelo nome do campo, e os ficheiros que juntou. Nunca mostra os
    # valores: estão guardados em cada versão do pedido, e o NIF e o IBAN são dados protegidos.

    Cenário: O fecho do procedimento
      Dado que Rui Matos aprovou o pedido "AC-2026-0147"
      E Carla Dias o aprovou no passo "Verificação financeira"
      E Joana Pires validou e fechou o pedido "AC-2026-0147"
      Quando Rui Matos abre o pedido "AC-2026-0147"
      Então o registo mais recente do histórico é "Joana Pires, Técnica de Recursos Humanos, validou e fechou o procedimento", com a data e a hora do fecho

    Esquema do Cenário: Uma correção diz o que mudou, sem os valores
      Dado que Rui Matos devolveu o pedido "AC-2026-0147" por "Preenchido incorretamente", com a mensagem "Corrija o pedido, por favor."
      E Ana Ferreira <corrigiu>, reenviando o pedido como versão 2
      Quando Rui Matos abre o pedido "AC-2026-0147"
      Então o registo mais recente do histórico é "<registo>"

      Exemplos:
        | corrigiu                                                                        | registo                                                                                                         |
        | corrigiu "Regresso" para "09/11/2026 19:10"                                     | Ana Ferreira, Técnica Superior, corrigiu e reenviou o pedido (versão 2): Regresso                               |
        | juntou "certificado_presenca.pdf"                                               | Ana Ferreira, Técnica Superior, corrigiu e reenviou o pedido (versão 2): juntou «certificado_presenca.pdf»      |
        | corrigiu "Regresso" para "09/11/2026 19:10" e juntou "certificado_presenca.pdf" | Ana Ferreira, Técnica Superior, corrigiu e reenviou o pedido (versão 2): Regresso; juntou «certificado_presenca.pdf» |
        | corrigiu "IBAN" para "PT50 0035 0000 9876 5432 1098 7"                          | Ana Ferreira, Técnica Superior, corrigiu e reenviou o pedido (versão 2): IBAN                                   |

    Cenário: Cada correção é comparada com a versão anterior
      Dado que Rui Matos devolveu o pedido "AC-2026-0147" por "Preenchido incorretamente", com a mensagem "Corrija o pedido, por favor."
      E Ana Ferreira corrigiu "Regresso" para "09/11/2026 19:10", reenviando o pedido como versão 2
      E Rui Matos devolveu o pedido "AC-2026-0147" por "Preenchido incorretamente", com a mensagem "Falta corrigir o destino."
      E Ana Ferreira corrigiu "Destino" para "Porto", reenviando o pedido como versão 3
      Quando Rui Matos abre o pedido "AC-2026-0147"
      Então o registo mais recente do histórico é "Ana Ferreira, Técnica Superior, corrigiu e reenviou o pedido (versão 3): Destino"
      E o histórico ainda mostra "Ana Ferreira, Técnica Superior, corrigiu e reenviou o pedido (versão 2): Regresso"

  @browser
  Regra: O registo mais recente aparece primeiro
    # A linha «Passou ao passo …» fica por baixo da decisão a que pertence.

    Cenário: O histórico do mais recente para o mais antigo
      Dado que Rui Matos está a rever o pedido "AC-2026-0147"
      Quando Rui Matos escolhe «Ver histórico»
      Então a lista do histórico mostra, por esta ordem
        | linha                                                                       |
        | Rui Matos, Chefe de Divisão, aceitou a tarefa «Validação da chefia»         |
        | Ana Ferreira, Técnica Superior, submeteu o pedido                           |
        | Passou ao passo «Validação da chefia», com Chefias da unidade do requerente |

  Regra: Os registos não se alteram nem se apagam
    # A base de dados recusa alterar ou apagar um registo, venha o pedido de onde vier (teste de
    # integração). Desfazer uma decisão acrescenta um registo e não apaga a decisão (UC17).

    Cenário: Uma correção não apaga a devolução
      Dado que Rui Matos devolveu o pedido "AC-2026-0147" por "Preenchido incorretamente", com a mensagem "Corrija a data de regresso, por favor."
      E Ana Ferreira corrigiu "Regresso" para "09/11/2026 19:10", reenviando o pedido como versão 2
      Quando Rui Matos abre o pedido "AC-2026-0147"
      Então o histórico ainda mostra "Rui Matos, Chefe de Divisão, devolveu para correção: Preenchido incorretamente", com a mensagem "Corrija a data de regresso, por favor."

  Regra: Só quem tem ou teve uma tarefa do pedido vê o histórico; o requerente vê o estado do pedido e quando mudou
    # Decisão da equipa (12/12/2026), que muda o protótipo: o requerente não vê os passos nem o
    # histórico, só o estado («Em análise», «Devolvido para correção», «Rejeitado», «Fechado») e as
    # mudanças de estado, com a data e a hora. Aprovações de cada passo, tarefas aceites ou libertadas
    # e passagens que falharam não mudam o estado, por isso não aparecem.
    # Ninguém revê o próprio pedido (UC17, CPA art. 69.º): quem tem uma tarefa nunca é o requerente.

    Cenário: Quem já decidiu o seu passo continua a ver o histórico
      Dado que Rui Matos aprovou o pedido "AC-2026-0147"
      Quando Rui Matos abre o pedido "AC-2026-0147"
      Então o histórico mostra "Rui Matos, Chefe de Divisão, aprovou o passo «Validação da chefia»"

    Cenário: A requerente não vê o histórico nem os passos
      Dado que Rui Matos aprovou o pedido "AC-2026-0147"
      Quando Ana Ferreira abre o pedido "AC-2026-0147"
      Então Ana Ferreira não vê o histórico nem os passos do pedido

    Esquema do Cenário: A requerente vê o estado do pedido e as mudanças de estado
      Dado que o pedido "AC-2026-0147" foi <o que aconteceu>
      Quando Ana Ferreira abre o pedido "AC-2026-0147"
      Então Ana Ferreira vê o estado «<estado>»
      E as mudanças de estado "<mudanças>", da mais recente para a mais antiga, cada uma com a data e a hora

      Exemplos:
        | o que aconteceu                                      | estado                  | mudanças                                                  |
        | aprovado por Rui Matos                               | Em análise              | Submetido                                                 |
        | devolvido por Rui Matos                              | Devolvido para correção | Devolvido para correção; Submetido                        |
        | devolvido por Rui Matos e reenviado por Ana Ferreira | Em análise              | Reenviado (versão 2); Devolvido para correção; Submetido  |
        | rejeitado por Rui Matos                              | Rejeitado               | Rejeitado; Submetido                                      |
        | fechado por Joana Pires                              | Fechado                 | Fechado; Submetido                                        |
        # Até o UC22 existir, aprovar o último passo fecha o procedimento sem o registo do fecho.
        | aprovado em todos os passos                          | Fechado                 | Fechado; Submetido                                        |

    Cenário: Uma decisão desfeita não aparece nas mudanças de estado
      # O registo de auditoria guarda a devolução e o desfazer; para a requerente, o estado não mudou.
      Dado que Rui Matos devolveu o pedido "AC-2026-0147" por "Preenchido incorretamente", com a mensagem "Corrija o pedido, por favor."
      E Rui Matos desfez a devolução
      Quando Ana Ferreira abre o pedido "AC-2026-0147"
      Então Ana Ferreira vê o estado «Em análise»
      E as mudanças de estado "Submetido", da mais recente para a mais antiga, cada uma com a data e a hora

  Regra: A primeira vez que alguém com uma tarefa abre cada versão do pedido, ou cada ficheiro, fica guardada no registo de auditoria, fora do histórico
    # Para responder a perguntas como «o revisor chegou a abrir os comprovativos?» numa reclamação ou
    # numa auditoria. No MVP ninguém vê as consultas: uma história à parte dará a quem audita uma
    # forma de as ler.
    # Uma consulta prova que o pedido ou o ficheiro foi aberto, não que foi lido. Abrir um ficheiro
    # no navegador ou transferi-lo conta da mesma maneira.

    Esquema do Cenário: Abrir duas vezes guarda uma só consulta
      Quando Rui Matos abre <o quê> duas vezes
      Então o registo de auditoria guarda uma consulta de Rui Matos <a quê>, com a data e a hora da primeira

      Exemplos:
        | o quê                                                 | a quê                              |
        | o pedido "AC-2026-0147"                               | à versão 1 do pedido "AC-2026-0147" |
        | o ficheiro "fatura_hotel.pdf" do pedido "AC-2026-0147" | ao ficheiro "fatura_hotel.pdf"     |

    Cenário: Uma nova versão conta como uma nova consulta
      Dado que Rui Matos abriu o pedido "AC-2026-0147"
      E Rui Matos devolveu o pedido "AC-2026-0147" por "Preenchido incorretamente", com a mensagem "Corrija o pedido, por favor."
      E Ana Ferreira corrigiu "Regresso" para "09/11/2026 19:10", reenviando o pedido como versão 2
      Quando Rui Matos abre o pedido "AC-2026-0147"
      Então o registo de auditoria guarda as consultas de Rui Matos às versões 1 e 2 do pedido "AC-2026-0147"

    Cenário: As consultas da requerente não ficam guardadas
      Quando Ana Ferreira abre o pedido "AC-2026-0147" e o ficheiro "fatura_hotel.pdf"
      Então o registo de auditoria não guarda nenhuma consulta de Ana Ferreira

    Cenário: As consultas não aparecem no histórico
      Dado que Rui Matos abriu o pedido "AC-2026-0147" e o ficheiro "fatura_hotel.pdf"
      Quando Rui Matos abre o pedido "AC-2026-0147"
      Então o histórico tem um só registo, "Ana Ferreira, Técnica Superior, submeteu o pedido"
